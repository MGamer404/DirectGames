//! Unpacks the .7z and .rar files people share mods in, file by file and never outside the folder.
use std::{fs, io::{self, Read}, path::{Component, Path, PathBuf}};

/// Said as it is to the user.
const LOCKED: &str = "This archive has a password";

pub fn unpack(file: &Path, to: &Path) -> Result<usize, String> {
    let mut head = [0u8; 8];
    let n = fs::File::open(file).and_then(|mut f| f.read(&mut head)).map_err(|e| e.to_string())?;
    if head[..n].starts_with(b"7z\xBC\xAF\x27\x1C") { seven(file, to) } else if head[..n].starts_with(b"Rar!") { rar(file, to) } else { Err("no archive in it".into()) }
}

/// A place in `to` for an archive's `name`; None for anything that leads elsewhere.
fn place(to: &Path, name: &str) -> Option<PathBuf> {
    let name = name.replace('\\', "/");
    let p = Path::new(&name);
    (!name.is_empty() && !name.contains('\0') && p.components().all(|c| matches!(c, Component::Normal(_)))).then(|| to.join(p))
}

fn create(at: &Path) -> io::Result<fs::File> {
    if let Some(d) = at.parent() { fs::create_dir_all(d)?; }
    fs::File::create(at)
}

fn seven(file: &Path, to: &Path) -> Result<usize, String> {
    let mut archive = sevenz_rust2::ArchiveReader::open(file, sevenz_rust2::Password::empty()).map_err(wrong)?;
    let mut count = 0;
    archive.for_each_entries(|entry, from| {
        if entry.is_directory() { return Ok(true) }
        let at = place(to, entry.name()).ok_or_else(|| io::Error::other("unsafe path"))?;
        io::copy(from, &mut create(&at)?)?;
        count += 1;
        Ok(true)
    }).map_err(wrong)?;
    Ok(count)
}

fn wrong(e: sevenz_rust2::Error) -> String {
    let t = format!("{e:?}");
    if t.contains("Password") || t.contains("AES") { LOCKED.into() } else { e.to_string() }
}

fn rar(file: &Path, to: &Path) -> Result<usize, String> {
    let mut archive = rar_reader::Archive::open_path(file, rar_reader::Limits::default()).map_err(|e| wrong_rar(&e))?;
    let mut count = 0;
    for i in 0..archive.entries().len() {
        let entry = &archive.entries()[i];
        // Links are left out.
        if !entry.is_file() { continue }
        let at = entry.sanitized_path().map_err(|e| wrong_rar(&e)).and_then(|p| place(to, &p).ok_or_else(|| "unsafe path".to_string()))?;
        let mut out = io::BufWriter::with_capacity(1 << 16, create(&at).map_err(|e| e.to_string())?);
        archive.extract(i, &mut out).map_err(|e| wrong_rar(&e))?;
        io::Write::flush(&mut out).map_err(|e| e.to_string())?;
        count += 1;
    }
    Ok(count)
}

fn wrong_rar(e: &impl std::fmt::Debug) -> String {
    let t = format!("{e:?}");
    if t.contains("Encrypt") { LOCKED.into() } else { t }
}

#[no_mangle]
pub extern "system" fn Java_com_directgames_core_Seven_all<'a>(mut env: jni::JNIEnv<'a>, _: jni::objects::JClass<'a>, file: jni::objects::JString<'a>, to: jni::objects::JString<'a>) -> jni::sys::jint {
    let mut read = |s: &jni::objects::JString| env.get_string(s).map(String::from).unwrap_or_default();
    let (file, to) = (read(&file), read(&to));
    let done = std::panic::catch_unwind(|| unpack(Path::new(&file), Path::new(&to))).unwrap_or_else(|_| Err("a fault".into()));
    done.map_or_else(|w| { let _ = env.throw_new("java/io/IOException", w); -1 }, |n| n as i32)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn nothing_leaves_the_folder() {
        let to = Path::new("/x");
        assert_eq!(place(to, "a\\b/c.txt"), Some("/x/a/b/c.txt".into()));
        for bad in ["../a", "a/../../b", "/etc/a", "", "a\0b"] { assert_eq!(place(to, bad), None, "{bad:?}"); }
    }

    /// PACKS=folder with archives cargo test --lib packs -- --ignored --nocapture
    #[test] #[ignore]
    fn takes_archives_out() {
        for f in fs::read_dir(std::env::var("PACKS").unwrap()).unwrap() {
            let f = f.unwrap().path();
            let to = std::env::temp_dir().join(format!("packs-{}", std::process::id()));
            println!("{}: {:?}", f.display(), unpack(&f, &to));
            let _ = fs::remove_dir_all(&to);
        }
    }
}
