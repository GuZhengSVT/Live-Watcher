use std::ffi::{CStr, CString, c_char};
use std::path::Path;

/// # Safety
/// Both arguments must remain valid, NUL-terminated UTF-8 strings until return.
/// The caller serializes commands and releases each result using lw_free.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn lw_call(directory: *const c_char, payload: *const c_char) -> *mut c_char {
    let result = std::panic::catch_unwind(|| {
        let directory = unsafe { CStr::from_ptr(directory) }.to_str().ok()?;
        let payload = unsafe { CStr::from_ptr(payload) }.to_str().ok()?;
        CString::new(livewatcher_commands::call(Path::new(directory), payload)).ok()
    });
    result.ok().flatten().map_or(std::ptr::null_mut(), CString::into_raw)
}

/// # Safety
/// Pass only a live result of lw_call, exactly once.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn lw_free(result: *mut c_char) {
    drop(unsafe { CString::from_raw(result) });
}
