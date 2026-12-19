//! Android stubs for the desktop browser-cookie import surface.
//!
//! There is no CEF browser engine on Android (the embedded browser becomes a
//! system WebView in a later phase), and other browsers' cookie databases are
//! not readable from another app's sandbox. These modules keep the desktop
//! call sites compiling with honest empty/unsupported answers instead of
//! pretending an import happened. Cookie *file* import still works through
//! `super::read_cookie_file`, which only needs `database::read_regular_bounded`.

pub mod database {
    use std::io::Read;
    use std::path::{Path, PathBuf};

    use super::super::ImportFailure;

    /// Private scratch root where temporary SQLite copies would live on desktop.
    pub struct SnapshotScratch {
        pub directory: PathBuf,
    }

    impl SnapshotScratch {
        pub fn new(directory: PathBuf) -> Self {
            Self { directory }
        }

        pub fn default_dir() -> PathBuf {
            std::env::temp_dir().join("opencode-browser-import-scratch")
        }
    }

    pub fn sweep_snapshots(_scratch: &SnapshotScratch) {}

    /// Reads a regular, non-symlink file with a hard size cap.
    pub fn read_regular_bounded(path: &Path, max_bytes: u64) -> Result<Vec<u8>, ImportFailure> {
        let meta = std::fs::symlink_metadata(path).map_err(|_| ImportFailure::Read)?;
        if meta.file_type().is_symlink() || !meta.is_file() || meta.len() > max_bytes {
            return Err(ImportFailure::Read);
        }
        let mut file = std::fs::File::open(path).map_err(|_| ImportFailure::Read)?;
        let mut bytes = Vec::new();
        file.by_ref()
            .take(max_bytes + 1)
            .read_to_end(&mut bytes)
            .map_err(|_| ImportFailure::Read)?;
        if bytes.len() as u64 > max_bytes {
            return Err(ImportFailure::Read);
        }
        Ok(bytes)
    }

    pub fn snapshot_database<T, F>(
        _file: &Path,
        _scratch: &SnapshotScratch,
        _read: F,
    ) -> Result<T, ImportFailure>
    where
        F: FnOnce(&rusqlite::Connection) -> Result<T, rusqlite::Error>,
    {
        Err(ImportFailure::Read)
    }
}

pub mod icons {
    use std::path::{Path, PathBuf};

    /// A browser's icon: straight-alpha RGBA pixels or an encoded PNG.
    pub enum AppIcon {
        Rgba { width: u32, height: u32, pixels: Vec<u8> },
        Png(Vec<u8>),
    }

    pub fn application(_source_id: &str) -> Option<PathBuf> {
        None
    }

    pub fn application_icon(_path: &Path) -> Option<AppIcon> {
        None
    }
}

pub mod sources {
    use std::path::PathBuf;

    use super::super::{
        BrowserEngineKind, BrowserSource, CookieHost, CookieRead, ImportFailure, SiteList,
    };
    use super::database::SnapshotScratch;

    pub fn list_sources() -> Vec<BrowserSource> {
        Vec::new()
    }

    pub fn list_source_sites(
        _source_id: &str,
        _profile_id: &str,
        _scratch: &SnapshotScratch,
        _now_secs: f64,
    ) -> SiteList {
        SiteList::Failed {
            reason: ImportFailure::Read,
        }
    }

    pub fn source_history_database(
        _source_id: &str,
        _profile_id: &str,
    ) -> Option<(BrowserEngineKind, PathBuf)> {
        None
    }

    pub fn read_source_hosts(
        _source_id: &str,
        _profile_id: &str,
        _scratch: &SnapshotScratch,
    ) -> Result<Vec<CookieHost>, ImportFailure> {
        Err(ImportFailure::Read)
    }

    pub fn read_source_cookies(
        _source_id: &str,
        _profile_id: &str,
        _scratch: &SnapshotScratch,
        _chosen_sites: Option<&[String]>,
    ) -> Result<CookieRead, ImportFailure> {
        Err(ImportFailure::Read)
    }

}

pub mod electron {
    use std::path::PathBuf;

    use super::super::{CookieRead, ImportFailure};
    use super::database::SnapshotScratch;

    /// Outcome of a strictly read-only, non-interactive read of Electron's
    /// browser cookie store. On Android there is no Electron store to read.
    #[derive(Debug)]
    pub enum SilentElectronRead {
        Read {
            source_dir: PathBuf,
            read: CookieRead,
        },
        NoSource,
        KeyUnavailable,
        Failed(ImportFailure),
    }

    pub fn read_electron_cookies_silent(
        _official_dirs: &[PathBuf],
        _scratch: &SnapshotScratch,
    ) -> SilentElectronRead {
        SilentElectronRead::NoSource
    }
}

pub mod local_storage {
    use std::path::Path;

    use super::super::ImportFailure;
    use super::database::SnapshotScratch;

    pub fn sites_with_local_storage(
        _profile: &Path,
        _scratch: &SnapshotScratch,
    ) -> Result<Vec<String>, ImportFailure> {
        Ok(Vec::new())
    }
}
