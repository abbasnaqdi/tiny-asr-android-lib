//! Thin JNI exports for `com.tinyasr.android.internal.JniNativeBridge`.
//!
//! Framework: every export catches panics, never throws Java exceptions, and reports failures via
//! a thread-local last-error string (`nativeLastError`) or an `!ERR!` sentinel for string results.
//! Kotlin maps these to typed exceptions.

use std::cell::RefCell;
use std::ffi::c_void;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;

use jni::objects::{JFloatArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jsize, jstring};
use jni::JNIEnv;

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

fn new_string(env: &mut JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(j) => j.into_raw(),
        Err(e) => {
            set_err(format!("jni: {e}"));
            std::ptr::null_mut()
        }
    }
}

fn result_string(env: &mut JNIEnv, r: Result<String, String>) -> jstring {
    match r {
        Ok(s) => new_string(env, &s),
        Err(e) => new_string(env, &format!("!ERR!{e}")),
    }
}

fn read_string(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s).map(|x| x.into()).map_err(|e| format!("jni string: {e}"))
}

fn read_opt_string(env: &mut JNIEnv, s: &JString) -> Result<Option<String>, String> {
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

fn read_samples(env: &mut JNIEnv, arr: &JFloatArray, offset: jint, count: jint) -> Result<Vec<f32>, String> {
    if offset < 0 || count < 0 {
        return Err(format!("invalid audio slice: offset {offset}, count {count}"));
    }
    let len = env.get_array_length(arr).map_err(|e| format!("jni float array: {e}"))?;
    if offset as i64 + count as i64 > len as i64 {
        return Err(format!("invalid audio slice: offset {offset}, count {count}, length {len}"));
    }
    let mut buf = vec![0f32; count as usize];
    if count > 0 {
        env.get_float_array_region(arr, offset, &mut buf).map_err(|e| format!("jni float array: {e}"))?;
    }
    Ok(buf)
}

fn read_hints(env: &mut JNIEnv, title: &JString, desc: &JString, caption: &JString, phrases: &JObjectArray, boost: jfloat) -> Result<ContextHints, String> {
    let mut list = Vec::new();
    let pobj: &JObject = phrases.as_ref();
    if !pobj.is_null() {
        let len = env.get_array_length(phrases).map_err(|e| format!("jni array: {e}"))?;
        for i in 0..len {
            let obj = env.get_object_array_element(phrases, i).map_err(|e| format!("jni array elem: {e}"))?;
            let js = JString::from(obj);
            let s = read_string(env, &js)?;
            let _ = env.delete_local_ref(js);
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

fn return_string_array(env: &mut JNIEnv, items: &[String]) -> jni::sys::jobjectArray {
    let cls = match env.find_class("java/lang/String") {
        Ok(c) => c,
        Err(e) => {
            set_err(format!("jni: {e}"));
            return std::ptr::null_mut();
        }
    };
    let arr = match env.new_object_array(items.len() as jsize, cls, JObject::null()) {
        Ok(a) => a,
        Err(e) => {
            set_err(format!("jni: {e}"));
            return std::ptr::null_mut();
        }
    };
    for (i, s) in items.iter().enumerate() {
        let js = match env.new_string(s) {
            Ok(j) => j,
            Err(e) => {
                set_err(format!("jni: {e}"));
                return std::ptr::null_mut();
            }
        };
        if let Err(e) = env.set_object_array_element(&arr, i as jsize, &js) {
            set_err(format!("jni: {e}"));
            return std::ptr::null_mut();
        }
        let _ = env.delete_local_ref(js);
    }
    arr.into_raw()
}

fn return_floats(env: &mut JNIEnv, data: &[f32]) -> jni::sys::jfloatArray {
    match env.new_float_array(data.len() as jsize) {
        Ok(a) => {
            if let Err(e) = env.set_float_array_region(&a, 0, data) {
                set_err(format!("jni: {e}"));
                return std::ptr::null_mut();
            }
            a.into_raw()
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

// ------------------------------------------------------------------------------------------- exports

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeVersion(_env: JNIEnv, _this: JObject) -> jint {
    10
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLastError(mut env: JNIEnv, _this: JObject) -> jstring {
    let s = LAST_ERROR.with(|e| e.borrow().clone());
    new_string(&mut env, &s)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativePinCurrentThreadToBigCores(_env: JNIEnv, _this: JObject) -> jint {
    catch(|| Ok(affinity::pin_to_big_cores() as jint)).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLoadModels(
    mut env: JNIEnv,
    _this: JObject,
    asr_path: JString,
    vad_path: JString,
    para_path: JString,
    threads: jint,
) -> jlong {
    let r = catch(|| {
        let asr = read_string(&mut env, &asr_path)?;
        let vad = read_string(&mut env, &vad_path)?;
        let para = read_opt_string(&mut env, &para_path)?;
        ModelsHandle::load(Path::new(&asr), Path::new(&vad), para.as_deref().map(Path::new), threads.max(1) as usize)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeModelsLanguages(mut env: JNIEnv, _this: JObject, handle: jlong) -> jni::sys::jobjectArray {
    match catch(|| Ok(h_models(handle)?.languages())) {
        Ok(v) => return_string_array(&mut env, &v),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeModelsChunkMs(_env: JNIEnv, _this: JObject, handle: jlong) -> jint {
    catch(|| Ok(h_models(handle)?.chunk_ms() as jint)).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFreeModels(_env: JNIEnv, _this: JObject, handle: jlong) {
    free_handle::<ModelsHandle>(handle);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionNew(
    mut env: JNIEnv,
    _this: JObject,
    models: jlong,
    lang: JString,
    beam: jint,
    low_cpu: jboolean,
    title: JString,
    description: JString,
    caption: JString,
    phrases: JObjectArray,
    boost: jfloat,
) -> jlong {
    let r = catch(|| {
        let m = h_models(models)?;
        let lang = read_string(&mut env, &lang)?;
        let hints = read_hints(&mut env, &title, &description, &caption, &phrases, boost)?;
        let cfg = SessionConfig { lang, beam: beam.max(0) as u32, low_cpu: low_cpu != 0, hints };
        SessionHandle::new(m.models_ptr(), cfg)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionPush(
    mut env: JNIEnv,
    _this: JObject,
    session: jlong,
    pcm: JFloatArray,
    offset: jint,
    count: jint,
) -> jstring {
    let r = catch(|| {
        let s = h_session(session)?;
        let samples = read_samples(&mut env, &pcm, offset, count)?;
        Ok(s.push(&samples))
    });
    result_string(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionFinish(mut env: JNIEnv, _this: JObject, session: jlong) -> jstring {
    let r = catch(|| Ok(h_session(session)?.finish()));
    result_string(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionLang(mut env: JNIEnv, _this: JObject, session: jlong) -> jstring {
    let r = catch(|| Ok(h_session(session)?.lang()));
    result_string(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeSessionFree(_env: JNIEnv, _this: JObject, session: jlong) {
    free_handle::<SessionHandle>(session);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileNew(
    mut env: JNIEnv,
    _this: JObject,
    models: jlong,
    lang: JString,
    beam: jint,
    title: JString,
    description: JString,
    caption: JString,
    phrases: JObjectArray,
    boost: jfloat,
) -> jlong {
    let r = catch(|| {
        let m = h_models(models)?;
        let lang = read_string(&mut env, &lang)?;
        let hints = read_hints(&mut env, &title, &description, &caption, &phrases, boost)?;
        FileHandle::new(m.models_ptr(), &lang, beam.max(0) as u32, &hints)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFilePush(
    mut env: JNIEnv,
    _this: JObject,
    file: jlong,
    pcm: JFloatArray,
    offset: jint,
    count: jint,
) {
    let r = catch(|| {
        let f = h_file(file)?;
        let samples = read_samples(&mut env, &pcm, offset, count)?;
        f.push(&samples);
        Ok(())
    });
    if let Err(e) = r {
        set_err(e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileFinish(_env: JNIEnv, _this: JObject, file: jlong) {
    if let Err(e) = catch(|| {
        h_file(file)?.finish();
        Ok(())
    }) {
        set_err(e);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileNext(mut env: JNIEnv, _this: JObject, file: jlong) -> jstring {
    let r = catch(|| {
        let f = h_file(file)?;
        Ok(f.next().unwrap_or_default())
    });
    match r {
        Ok(s) if s.is_empty() => std::ptr::null_mut(),
        Ok(s) => new_string(&mut env, &s),
        Err(e) => new_string(&mut env, &format!("!ERR!{e}")),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFilePosition(_env: JNIEnv, _this: JObject, file: jlong) -> jfloat {
    catch(|| Ok(h_file(file)?.position())).unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileDuration(_env: JNIEnv, _this: JObject, file: jlong) -> jfloat {
    catch(|| Ok(h_file(file)?.duration())).unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileLang(mut env: JNIEnv, _this: JObject, file: jlong) -> jstring {
    let r = catch(|| Ok(h_file(file)?.lang()));
    result_string(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeFileFree(_env: JNIEnv, _this: JObject, file: jlong) {
    free_handle::<FileHandle>(file);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidLoad(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
    vad_path: JString,
    threads: jint,
) -> jlong {
    let r = catch(|| {
        let p = read_string(&mut env, &path)?;
        let v = read_string(&mut env, &vad_path)?;
        LidHandle::load(Path::new(&p), Path::new(&v), threads.max(1) as usize)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidLanguages(mut env: JNIEnv, _this: JObject, handle: jlong) -> jni::sys::jobjectArray {
    match catch(|| Ok(h_lid(handle)?.languages())) {
        Ok(v) => return_string_array(&mut env, &v),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidDetect(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    pcm: JFloatArray,
    offset: jint,
    count: jint,
) -> jstring {
    let r = catch(|| {
        let l = h_lid(handle)?;
        let samples = read_samples(&mut env, &pcm, offset, count)?;
        Ok(engine::format_detect(l.detect(&samples)).unwrap_or_default())
    });
    match r {
        Ok(s) if s.is_empty() => std::ptr::null_mut(),
        Ok(s) => new_string(&mut env, &s),
        Err(e) => new_string(&mut env, &format!("!ERR!{e}")),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidSpeechSeconds(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    pcm: JFloatArray,
    offset: jint,
    count: jint,
) -> jdouble {
    catch(|| {
        let l = h_lid(handle)?;
        let samples = read_samples(&mut env, &pcm, offset, count)?;
        Ok(l.speech_seconds(&samples))
    })
    .unwrap_or(-1.0)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidPredict(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    pcm: JFloatArray,
    offset: jint,
    count: jint,
) -> jni::sys::jfloatArray {
    let r = catch(|| {
        let l = h_lid(handle)?;
        let samples = read_samples(&mut env, &pcm, offset, count)?;
        Ok(l.predict(&samples))
    });
    match r {
        Ok(v) => return_floats(&mut env, &v),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeLidFree(_env: JNIEnv, _this: JObject, handle: jlong) {
    free_handle::<LidHandle>(handle);
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeResamplerNew(_env: JNIEnv, _this: JObject, source_rate: jint) -> jlong {
    let r = catch(|| {
        if source_rate <= 0 {
            return Err(format!("resampler: unsupported sample rate {source_rate}"));
        }
        StreamResampler::new(source_rate as u32).map(Box::new)
    });
    handle_result(r)
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeResamplerProcess(
    mut env: JNIEnv,
    _this: JObject,
    handle: jlong,
    pcm: JFloatArray,
    offset: jint,
    count: jint,
    eof: jboolean,
) -> jni::sys::jfloatArray {
    let r = catch(|| {
        let rs = h_resampler(handle)?;
        let samples = read_samples(&mut env, &pcm, offset, count)?;
        Ok(rs.process(&samples, eof != 0))
    });
    match r {
        Ok(v) => return_floats(&mut env, &v),
        Err(e) => {
            set_err(e);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_tinyasr_android_internal_JniNativeBridge_nativeResamplerFree(_env: JNIEnv, _this: JObject, handle: jlong) {
    free_handle::<StreamResampler>(handle);
}

#[allow(dead_code)]
fn _keep_c_void(_: *mut c_void) {}
