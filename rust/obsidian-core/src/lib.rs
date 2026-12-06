pub mod crypto;
#[cfg(feature = "desktop")]
pub mod github;
pub mod models;
pub mod qr;
#[cfg(feature = "desktop")]
pub mod storage;
#[cfg(feature = "desktop")]
pub mod vault;

use thiserror::Error;

pub type VaultResult<T> = Result<T, VaultError>;

#[derive(Debug, Error)]
pub enum VaultError {
    #[error("{0}")]
    InvalidInput(String),

    #[error("{0}")]
    AuthFailed(String),

    #[error("{0}")]
    Crypto(String),

    #[error("{0}")]
    Storage(String),

    #[error("{0}")]
    Network(String),

    #[error("{0}")]
    Qr(String),

    #[error("{0}")]
    NotInitialized(String),

    #[error("{0}")]
    Locked(String),
}

/// Compile-time GitHub OAuth Client ID (injected via GITHUB_OAUTH_CLIENT_ID env var in CI or build).
pub fn built_in_github_oauth_client_id() -> &'static str {
    option_env!("GITHUB_OAUTH_CLIENT_ID")
        .unwrap_or("")
        .trim()
}

/// Returns human-readable Rust engine banner for diagnostics & UI badges.
pub fn engine_version_banner() -> String {
    format!(
        "Rust obsidian-core v{} (AES-256-GCM · Zeroize)",
        env!("CARGO_PKG_VERSION")
    )
}
