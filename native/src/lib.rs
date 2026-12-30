//! TinyASR Android JNI wrapper. Public Rust modules are unit-testable; `jni_api` exposes the
//! `com.tinyasr.android.internal.JniNativeBridge` natives.

pub mod affinity;
pub mod engine;
pub mod event;
mod jni_api;
pub mod resample;
