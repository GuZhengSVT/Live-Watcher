use jni::{
    EnvUnowned,
    errors::ThrowRuntimeExAndDefault,
    objects::{JObject, JString},
    sys::jstring,
};
use std::path::PathBuf;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_guzhengsvt_livewatcher_NativeCore_call<'local>(
    mut unowned: EnvUnowned<'local>,
    _receiver: JObject<'local>,
    directory: JString<'local>,
    payload: JString<'local>,
) -> jstring {
    unowned
        .with_env(|env| -> jni::errors::Result<jstring> {
            let directory = PathBuf::from(directory.try_to_string(env)?);
            let payload = payload.try_to_string(env)?;
            let encoded = livewatcher_commands::call(&directory, &payload);
            Ok(JString::new(env, encoded)?.into_raw())
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}
