//! Thin JNI exports for `com.tinyasr.android.internal.JniTranslateBridge`.
//! Every export catches panics and reports failures via a thread-local error string.

use std::cell::RefCell;
use std::path::Path;

use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jfloat, jint, jlong, jstring};
use jni::{Env, EnvUnowned, Outcome};

use crate::affinity;
use crate::translate::TranslateHandle;

thread_local! {
    static LAST_ERROR: RefCell<String> = const { RefCell::new(String::new()) };
}

fn set_err(msg: impl Into<String>) {
    LAST_ERROR.with(|e| *e.borrow_mut() = msg.into());
}

fn panic_msg(p: &Box<dyn std::any::Any + Send>) -> String {
    if let Some(s) = p.downcast_ref::<&str>() {
        (*s).to_string()
    } else if let Some(s) = p.downcast_ref::<String>() {
        s.clone()
    } else {
        "unknown panic".to_string()
    }
}

fn catch<T>(f: impl FnOnce() -> Result<T, String>) -> Result<T, String> {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(f)) {
        Ok(r) => r,
        Err(p) => Err(format!("native panic: {}", panic_msg(&p))),
    }
}

struct JniErr(String);

impl From<jni::errors::Error> for JniErr {
    fn from(e: jni::errors::Error) -> Self {
        JniErr(format!("jni: {e}"))
    }
}

fn with_env<'caller, T>(
    env: &mut EnvUnowned<'caller>,
    f: impl FnOnce(&mut Env<'caller>) -> Result<T, String>,
) -> Result<T, String> {
    match env.with_env(|e| f(e).map_err(JniErr)).into_outcome() {
        Outcome::Ok(v) => Ok(v),
        Outcome::Err(JniErr(msg)) => Err(msg),
        Outcome::Panic(p) => Err(format!("native panic: {}", panic_msg(&p))),
    }
}

fn new_string(env: &mut Env<'_>, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(j) => j.into_raw(),
        Err(e) => {
            set_err(format!("jni: {e}"));
            std::ptr::null_mut()
        }
    }
}

fn read_string(env: &Env<'_>, s: &JString<'_>) -> Result<String, String> {
    s.try_to_string(env).map_err(|e| format!("jni string: {e}"))
}

fn handle_at(p: jlong) -> Result<&'static TranslateHandle, String> {
    if p == 0 {
        return Err("closed translator handle".into());
    }
    Ok(unsafe { &*(p as *const TranslateHandle) })
}

fn handle_result(r: Result<Box<TranslateHandle>, String>) -> jlong {
    match r {
        Ok(b) => Box::into_raw(b) as jlong,
        Err(e) => {
            set_err(e);
            0
        }
    }
}

fn free_handle(p: jlong) {
    let _ = catch(|| {
        if p != 0 {
            unsafe { drop(Box::from_raw(p as *mut TranslateHandle)) };
        }
        Ok(())
    });
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniTranslateBridge_nativeVersion(_env: EnvUnowned, _this: JObject) -> jint {
    tinytranslate_engine::version() as jint
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniTranslateBridge_nativeLastError(mut env: EnvUnowned, _this: JObject) -> jstring {
    let s = LAST_ERROR.with(|e| e.borrow().clone());
    with_env(&mut env, |env| Ok(new_string(env, &s))).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniTranslateBridge_nativePinCurrentThreadToBigCores(_env: EnvUnowned, _this: JObject) -> jint {
    catch(|| Ok(affinity::pin_to_big_cores() as jint)).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniTranslateBridge_nativeLoad<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    core_path: JString<'caller>,
    source_path: JString<'caller>,
    source_input_path: JString<'caller>,
    target_path: JString<'caller>,
    target_output_path: JString<'caller>,
    threads: jint,
) -> jlong {
    let r = with_env(&mut env, |env| {
        let core = read_string(env, &core_path)?;
        let source = read_string(env, &source_path)?;
        let source_input = read_string(env, &source_input_path)?;
        let target = read_string(env, &target_path)?;
        let target_output = read_string(env, &target_output_path)?;
        catch(|| {
            TranslateHandle::load(
                Path::new(&core),
                Path::new(&source),
                Path::new(&source_input),
                Path::new(&target),
                Path::new(&target_output),
                threads.max(1) as usize,
            )
        })
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniTranslateBridge_nativeTranslate<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
    text: JString<'caller>,
    beam: jint,
    is_html: jboolean,
    ctrl_mask: jint,
    length_penalty: jfloat,
    max_tokens_per_chunk: jint,
) -> jstring {
    let r = with_env(&mut env, |env| {
        let input = read_string(env, &text)?;
        catch(|| {
            let h = handle_at(handle)?;
            Ok(h.translate(
                &input,
                beam.max(0) as u32,
                is_html,
                ctrl_mask.max(0) as u32,
                length_penalty,
                max_tokens_per_chunk.max(0) as u32,
            ))
        })
    });
    match r {
        Ok(s) => with_env(&mut env, |env| Ok(new_string(env, &s))).unwrap_or(std::ptr::null_mut()),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniTranslateBridge_nativeFree(_env: EnvUnowned, _this: JObject, handle: jlong) {
    free_handle(handle);
}
