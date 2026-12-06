pub mod crypto;
pub mod github;
pub mod models;
pub mod qr;
pub mod storage;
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
