//! Thin JNI exports for `com.tinyasr.android.internal.JniNativeBridge`.
//!
//! Framework: every export catches panics, never throws Java exceptions, and reports failures via
//! a thread-local last-error string (`nativeLastError`) or an `!ERR!` sentinel for string results.
//! Kotlin maps these to typed exceptions. Updated for jni 0.22 (`EnvUnowned` + `Env`).

use std::cell::RefCell;
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;

use jni::objects::{JFloatArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring};
use jni::{Env, EnvUnowned, Outcome};

use crate::affinity;
use crate::engine::{self, ContextHints, FileHandle, LidHandle, ModelsHandle, SessionConfig, SessionHandle};
use crate::resample::StreamResampler;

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
    match catch_unwind(AssertUnwindSafe(f)) {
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

/// Upgrades the FFI `EnvUnowned` to an `Env` inside a panic-catching boundary and flattens
/// errors/panics back into our string protocol (never lets an unwind cross FFI).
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

fn result_string(env: &mut Env<'_>, r: Result<String, String>) -> jstring {
    match r {
        Ok(s) => new_string(env, &s),
        Err(e) => new_string(env, &format!("!ERR!{e}")),
    }
}

fn read_string(env: &Env<'_>, s: &JString<'_>) -> Result<String, String> {
    s.try_to_string(env).map_err(|e| format!("jni string: {e}"))
}

fn read_opt_string(env: &Env<'_>, s: &JString<'_>) -> Result<Option<String>, String> {
    let obj: &JObject = s.as_ref();
    if obj.is_null() {
        return Ok(None);
    }
    let v = read_string(env, s)?;
    if v.is_empty() {
        Ok(None)
    } else {
        Ok(Some(v))
    }
}

fn read_samples(env: &Env<'_>, arr: &JFloatArray<'_>, offset: jint, count: jint) -> Result<Vec<f32>, String> {
    if offset < 0 || count < 0 {
        return Err(format!("invalid audio slice: offset {offset}, count {count}"));
    }
    let len = arr.len(env).map_err(|e| format!("jni float array: {e}"))?;
    if offset as i64 + count as i64 > len as i64 {
        return Err(format!("invalid audio slice: offset {offset}, count {count}, length {len}"));
    }
    let mut buf = vec![0f32; count as usize];
    if count > 0 {
        arr.get_region(env, offset, &mut buf).map_err(|e| format!("jni float array: {e}"))?;
    }
    Ok(buf)
}

fn read_hints(
    env: &mut Env<'_>,
    title: &JString<'_>,
    desc: &JString<'_>,
    caption: &JString<'_>,
    phrases: &JObjectArray<'_, JString<'_>>,
    boost: jfloat,
) -> Result<ContextHints, String> {
    let mut list = Vec::new();
    let pobj: &JObject = phrases.as_ref();
    if !pobj.is_null() {
        let len = phrases.len(env).map_err(|e| format!("jni array: {e}"))?;
        for i in 0..len {
            let js = phrases.get_element(env, i).map_err(|e| format!("jni array elem: {e}"))?;
            let s = read_string(env, &js)?;
            env.delete_local_ref(js);
            list.push(s);
        }
    }
    Ok(ContextHints {
        title: read_opt_string(env, title)?,
        description: read_opt_string(env, desc)?,
        caption: read_opt_string(env, caption)?,
        phrases: list,
        boost,
    })
}

fn return_string_array(env: &mut Env<'_>, items: &[String]) -> jni::sys::jobjectArray {
    let empty = match JString::from_str(env, "") {
        Ok(s) => s,
        Err(e) => {
            set_err(format!("jni: {e}"));
            return std::ptr::null_mut();
        }
    };
    let arr = match JObjectArray::<JString>::new(env, items.len(), &empty) {
        Ok(a) => a,
        Err(e) => {
            set_err(format!("jni: {e}"));
            return std::ptr::null_mut();
        }
    };
    env.delete_local_ref(empty);
    for (i, s) in items.iter().enumerate() {
        let js = match env.new_string(s) {
            Ok(j) => j,
            Err(e) => {
                set_err(format!("jni: {e}"));
                return std::ptr::null_mut();
            }
        };
        if let Err(e) = arr.set_element(env, i, &js) {
            set_err(format!("jni: {e}"));
            return std::ptr::null_mut();
        }
        env.delete_local_ref(js);
    }
    arr.into_raw()
}

fn return_floats(env: &mut Env<'_>, data: &[f32]) -> jni::sys::jfloatArray {
    match JFloatArray::new(env, data.len()) {
        Ok(a) => {
            if let Err(e) = a.set_region(env, 0, data) {
                set_err(format!("jni: {e}"));
                return std::ptr::null_mut();
            }
            a.into_raw() as jni::sys::jfloatArray
        }
        Err(e) => {
            set_err(format!("jni: {e}"));
            std::ptr::null_mut()
        }
    }
}

fn h_models(p: jlong) -> Result<&'static mut ModelsHandle, String> {
    if p == 0 {
        return Err("closed models handle".into());
    }
    Ok(unsafe { &mut *(p as *mut ModelsHandle) })
}

fn h_session(p: jlong) -> Result<&'static mut SessionHandle, String> {
    if p == 0 {
        return Err("closed session handle".into());
    }
    Ok(unsafe { &mut *(p as *mut SessionHandle) })
}

fn h_file(p: jlong) -> Result<&'static mut FileHandle, String> {
    if p == 0 {
        return Err("closed file handle".into());
    }
    Ok(unsafe { &mut *(p as *mut FileHandle) })
}

fn h_lid(p: jlong) -> Result<&'static mut LidHandle, String> {
    if p == 0 {
        return Err("closed lid handle".into());
    }
    Ok(unsafe { &mut *(p as *mut LidHandle) })
}

fn h_resampler(p: jlong) -> Result<&'static mut StreamResampler, String> {
    if p == 0 {
        return Err("closed resampler handle".into());
    }
    Ok(unsafe { &mut *(p as *mut StreamResampler) })
}

fn handle_result<T>(r: Result<Box<T>, String>) -> jlong {
    match r {
        Ok(b) => Box::into_raw(b) as jlong,
        Err(e) => {
            set_err(e);
            0
        }
    }
}

fn free_handle<T>(p: jlong) {
    let _ = catch(|| {
        if p != 0 {
            unsafe { drop(Box::from_raw(p as *mut T)) };
        }
        Ok(())
    });
}

fn unwrap_ptr(r: Result<jstring, String>) -> jstring {
    r.unwrap_or(std::ptr::null_mut())
}

// ------------------------------------------------------------------------------------------- exports

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeVersion(_env: EnvUnowned, _this: JObject) -> jint {
    10
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLastError(mut env: EnvUnowned, _this: JObject) -> jstring {
    let s = LAST_ERROR.with(|e| {
        let s = e.borrow().clone();
        e.borrow_mut().clear();
        s
    });
    unwrap_ptr(with_env(&mut env, |env| Ok(new_string(env, &s))))
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativePinCurrentThreadToBigCores(_env: EnvUnowned, _this: JObject) -> jint {
    catch(|| Ok(affinity::pin_to_big_cores() as jint)).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLoadModels<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    asr_path: JString<'caller>,
    vad_path: JString<'caller>,
    para_path: JString<'caller>,
    threads: jint,
) -> jlong {
    let r = with_env(&mut env, |env| {
        let asr = read_string(env, &asr_path)?;
        let vad = read_string(env, &vad_path)?;
        let para = read_opt_string(env, &para_path)?;
        ModelsHandle::load(Path::new(&asr), Path::new(&vad), para.as_deref().map(Path::new), threads.max(1) as usize)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeModelsLanguages<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
) -> jni::sys::jobjectArray {
    let r = with_env(&mut env, |_env| catch(|| Ok(h_models(handle)?.languages())));
    match r {
        Ok(v) => with_env(&mut env, |env| Ok(return_string_array(env, &v))).unwrap_or(std::ptr::null_mut()),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeModelsChunkMs(_env: EnvUnowned, _this: JObject, handle: jlong) -> jint {
    catch(|| Ok(h_models(handle)?.chunk_ms() as jint)).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFreeModels(_env: EnvUnowned, _this: JObject, handle: jlong) {
    free_handle::<ModelsHandle>(handle);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionNew<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    models: jlong,
    lang: JString<'caller>,
    beam: jint,
    low_cpu: jboolean,
    title: JString<'caller>,
    description: JString<'caller>,
    caption: JString<'caller>,
    phrases: JObjectArray<'caller, JString<'caller>>,
    boost: jfloat,
) -> jlong {
    let r = with_env(&mut env, |env| {
        let m = h_models(models)?;
        let lang = read_string(env, &lang)?;
        let hints = read_hints(env, &title, &description, &caption, &phrases, boost)?;
        let cfg = SessionConfig { lang, beam: beam.max(0) as u32, low_cpu, hints };
        SessionHandle::new(m.models_ptr(), cfg)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionPush<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    session: jlong,
    pcm: JFloatArray<'caller>,
    offset: jint,
    count: jint,
) -> jstring {
    let out = with_env(&mut env, |env| {
        let r = catch(|| {
            let s = h_session(session)?;
            let samples = read_samples(env, &pcm, offset, count)?;
            Ok(s.push(&samples))
        });
        Ok(result_string(env, r))
    });
    unwrap_ptr(out)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionFinish<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    session: jlong,
) -> jstring {
    let out = with_env(&mut env, |env| {
        let r = catch(|| Ok(h_session(session)?.finish()));
        Ok(result_string(env, r))
    });
    unwrap_ptr(out)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionLang<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    session: jlong,
) -> jstring {
    let out = with_env(&mut env, |env| {
        let r = catch(|| Ok(h_session(session)?.lang()));
        Ok(result_string(env, r))
    });
    unwrap_ptr(out)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionFree(_env: EnvUnowned, _this: JObject, session: jlong) {
    free_handle::<SessionHandle>(session);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileNew<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    models: jlong,
    lang: JString<'caller>,
    beam: jint,
    title: JString<'caller>,
    description: JString<'caller>,
    caption: JString<'caller>,
    phrases: JObjectArray<'caller, JString<'caller>>,
    boost: jfloat,
) -> jlong {
    let r = with_env(&mut env, |env| {
        let m = h_models(models)?;
        let lang = read_string(env, &lang)?;
        let hints = read_hints(env, &title, &description, &caption, &phrases, boost)?;
        FileHandle::new(m.models_ptr(), &lang, beam.max(0) as u32, &hints)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFilePush<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    file: jlong,
    pcm: JFloatArray<'caller>,
    offset: jint,
    count: jint,
) {
    if let Err(e) = with_env(&mut env, |env| {
        let f = h_file(file)?;
        let samples = read_samples(env, &pcm, offset, count)?;
        f.push(&samples);
        Ok(())
    }) {
        set_err(e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileFinish(_env: EnvUnowned, _this: JObject, file: jlong) {
    if let Err(e) = catch(|| {
        h_file(file)?.finish();
        Ok(())
    }) {
        set_err(e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileNext<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    file: jlong,
) -> jstring {
    let out = with_env(&mut env, |env| {
        let r = catch(|| {
            let f = h_file(file)?;
            Ok(f.next().unwrap_or_default())
        });
        Ok(match r {
            Ok(s) if s.is_empty() => std::ptr::null_mut(),
            Ok(s) => new_string(env, &s),
            Err(e) => new_string(env, &format!("!ERR!{e}")),
        })
    });
    unwrap_ptr(out)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFilePosition(_env: EnvUnowned, _this: JObject, file: jlong) -> jfloat {
    catch(|| Ok(h_file(file)?.position())).unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileDuration(_env: EnvUnowned, _this: JObject, file: jlong) -> jfloat {
    catch(|| Ok(h_file(file)?.duration())).unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileLang<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    file: jlong,
) -> jstring {
    let out = with_env(&mut env, |env| {
        let r = catch(|| Ok(h_file(file)?.lang()));
        Ok(result_string(env, r))
    });
    unwrap_ptr(out)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileFree(_env: EnvUnowned, _this: JObject, file: jlong) {
    free_handle::<FileHandle>(file);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidLoad<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    path: JString<'caller>,
    vad_path: JString<'caller>,
    threads: jint,
) -> jlong {
    let r = with_env(&mut env, |env| {
        let p = read_string(env, &path)?;
        let v = read_string(env, &vad_path)?;
        LidHandle::load(Path::new(&p), Path::new(&v), threads.max(1) as usize)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidLanguages<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
) -> jni::sys::jobjectArray {
    let r = with_env(&mut env, |_env| catch(|| Ok(h_lid(handle)?.languages())));
    match r {
        Ok(v) => with_env(&mut env, |env| Ok(return_string_array(env, &v))).unwrap_or(std::ptr::null_mut()),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidDetect<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
    pcm: JFloatArray<'caller>,
    offset: jint,
    count: jint,
) -> jstring {
    let out = with_env(&mut env, |env| {
        let r = catch(|| {
            let l = h_lid(handle)?;
            let samples = read_samples(env, &pcm, offset, count)?;
            Ok(engine::format_detect(l.detect(&samples)).unwrap_or_default())
        });
        Ok(match r {
            Ok(s) if s.is_empty() => std::ptr::null_mut(),
            Ok(s) => new_string(env, &s),
            Err(e) => new_string(env, &format!("!ERR!{e}")),
        })
    });
    unwrap_ptr(out)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidSpeechSeconds<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
    pcm: JFloatArray<'caller>,
    offset: jint,
    count: jint,
) -> jdouble {
    with_env(&mut env, |env| {
        catch(|| {
            let l = h_lid(handle)?;
            let samples = read_samples(env, &pcm, offset, count)?;
            Ok(l.speech_seconds(&samples))
        })
    })
    .unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidPredict<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
    pcm: JFloatArray<'caller>,
    offset: jint,
    count: jint,
) -> jni::sys::jfloatArray {
    let r = with_env(&mut env, |env| {
        catch(|| {
            let l = h_lid(handle)?;
            let samples = read_samples(env, &pcm, offset, count)?;
            Ok(l.predict(&samples))
        })
    });
    match r {
        Ok(v) => with_env(&mut env, |env| Ok(return_floats(env, &v))).unwrap_or(std::ptr::null_mut()),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidFree(_env: EnvUnowned, _this: JObject, handle: jlong) {
    free_handle::<LidHandle>(handle);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeResamplerNew(_env: EnvUnowned, _this: JObject, source_rate: jint) -> jlong {
    let r = catch(|| {
        if source_rate <= 0 {
            return Err(format!("resampler: unsupported sample rate {source_rate}"));
        }
        StreamResampler::new(source_rate as u32).map(Box::new)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeResamplerProcess<'caller>(
    mut env: EnvUnowned<'caller>,
    _this: JObject<'caller>,
    handle: jlong,
    pcm: JFloatArray<'caller>,
    offset: jint,
    count: jint,
    eof: jboolean,
) -> jni::sys::jfloatArray {
    let r = with_env(&mut env, |env| {
        catch(|| {
            let rs = h_resampler(handle)?;
            let samples = read_samples(env, &pcm, offset, count)?;
            Ok(rs.process(&samples, eof))
        })
    });
    match r {
        Ok(v) => with_env(&mut env, |env| Ok(return_floats(env, &v))).unwrap_or(std::ptr::null_mut()),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeResamplerFree(_env: EnvUnowned, _this: JObject, handle: jlong) {
    free_handle::<StreamResampler>(handle);
}

#[allow(dead_code)]
fn _keep_c_void(_: *mut c_void) {}
