use obsidian_core::crypto::{
    self, EncryptedEnvelope, MasterKey, StrengthLevel, VaultMeta,
};
use obsidian_core::qr::{self, QrLoginSecretPayload};
use obsidian_core::VaultError;
use zeroize::Zeroize;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum NativeVaultError {
    #[error("{reason}")]
    InvalidInput { reason: String },
    #[error("{reason}")]
    AuthFailed { reason: String },
    #[error("{reason}")]
    Crypto { reason: String },
    #[error("{reason}")]
    Qr { reason: String },
}

impl From<VaultError> for NativeVaultError {
    fn from(value: VaultError) -> Self {
        match value {
            VaultError::InvalidInput(reason) => NativeVaultError::InvalidInput { reason },
            VaultError::AuthFailed(reason) => NativeVaultError::AuthFailed { reason },
            VaultError::Qr(reason) => NativeVaultError::Qr { reason },
            other => NativeVaultError::Crypto {
                reason: other.to_string(),
            },
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeEncryptedEnvelope {
    pub v: u32,
    pub alg: String,
    pub iv: String,
    pub ct: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativePasswordStrength {
    pub entropy_bits: f64,
    pub score: f32,
    pub level: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeQrEnvelope {
    pub app: String,
    pub v: u32,
    pub s: String,
    pub it: u32,
    pub iv: String,
    pub ct: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct NativeDecryptedQr {
    pub owner: String,
    pub repo: String,
    pub branch: String,
    pub token: String,
    pub auth_method: String,
    pub oauth_client_id: Option<String>,
    pub derived_key_bytes: Vec<u8>,
}

fn key_from_vec(mut raw: Vec<u8>) -> Result<MasterKey, NativeVaultError> {
    if raw.len() != 32 {
        raw.zeroize();
        return Err(NativeVaultError::Crypto {
            reason: format!("AES-256 key must be exactly 32 bytes (got {}).", raw.len()),
        });
    }
    let mut fixed = [0u8; 32];
    fixed.copy_from_slice(&raw);
    raw.zeroize();
    let key = MasterKey::from_bytes(fixed);
    fixed.zeroize();
    Ok(key)
}

#[uniffi::export]
pub fn rust_engine_version() -> String {
    obsidian_core::engine_version_banner()
}

#[uniffi::export]
pub fn generate_salt() -> Vec<u8> {
    crypto::generate_salt().to_vec()
}

#[uniffi::export]
pub fn derive_key_bytes(
    mut password: String,
    salt: Vec<u8>,
    iterations: u32,
) -> Result<Vec<u8>, NativeVaultError> {
    let key = crypto::derive_key(&password, &salt, iterations);
    password.zeroize();
    let key = key?;
    Ok(key.as_bytes().to_vec())
}

#[uniffi::export]
pub fn create_vault_meta_json(
    master_key_bytes: Vec<u8>,
    salt: Vec<u8>,
    iterations: u32,
) -> Result<String, NativeVaultError> {
    let key = key_from_vec(master_key_bytes)?;
    let meta = crypto::create_vault_meta(&key, &salt, iterations)?;
    serde_json::to_string(&meta).map_err(|e| NativeVaultError::Crypto {
        reason: format!("Failed to serialize VaultMeta: {e}"),
    })
}

#[uniffi::export]
pub fn verify_key_against_meta_json(master_key_bytes: Vec<u8>, meta_json: String) -> bool {
    let Ok(key) = key_from_vec(master_key_bytes) else {
        return false;
    };
    let Ok(meta) = serde_json::from_str::<VaultMeta>(&meta_json) else {
        return false;
    };
    crypto::verify_key_against_meta(&key, &meta)
}

#[uniffi::export]
pub fn encrypt_bytes_to_envelope(
    plaintext: Vec<u8>,
    key_bytes: Vec<u8>,
) -> Result<NativeEncryptedEnvelope, NativeVaultError> {
    let key = key_from_vec(key_bytes)?;
    let env = crypto::encrypt_bytes(&plaintext, &key)?;
    Ok(NativeEncryptedEnvelope {
        v: env.v,
        alg: env.alg,
        iv: env.iv,
        ct: env.ct,
    })
}

#[uniffi::export]
pub fn decrypt_envelope_to_bytes(
    envelope: NativeEncryptedEnvelope,
    key_bytes: Vec<u8>,
) -> Result<Vec<u8>, NativeVaultError> {
    let key = key_from_vec(key_bytes)?;
    let core_env = EncryptedEnvelope {
        v: envelope.v,
        alg: envelope.alg,
        iv: envelope.iv,
        ct: envelope.ct,
    };
    Ok(crypto::decrypt_bytes(&core_env, &key)?)
}

#[uniffi::export]
pub fn evaluate_password_strength(password: String) -> NativePasswordStrength {
    let res = crypto::evaluate_password_strength(&password);
    let level = match res.level {
        StrengthLevel::Weak => "WEAK",
        StrengthLevel::Fair => "FAIR",
        StrengthLevel::Strong => "STRONG",
        StrengthLevel::Fortress => "FORTRESS",
    };
    NativePasswordStrength {
        entropy_bits: res.entropy_bits,
        score: res.score,
        level: level.to_string(),
    }
}

#[uniffi::export]
pub fn generate_password(
    length: u32,
    include_uppercase: bool,
    include_lowercase: bool,
    include_digits: bool,
    include_symbols: bool,
    exclude_ambiguous: bool,
) -> String {
    crypto::generate_password(
        length as usize,
        include_uppercase,
        include_lowercase,
        include_digits,
        include_symbols,
        exclude_ambiguous,
    )
}

#[uniffi::export]
pub fn encode_encrypted_login_qr(
    owner: String,
    repo: String,
    branch: String,
    token: String,
    auth_method: String,
    oauth_client_id: Option<String>,
    meta_json: String,
    key_bytes: Vec<u8>,
) -> Result<String, NativeVaultError> {
    let key = key_from_vec(key_bytes)?;
    let meta: VaultMeta = serde_json::from_str(&meta_json).map_err(|e| NativeVaultError::Qr {
        reason: format!("Invalid vault metadata JSON: {e}"),
    })?;
    let secret = QrLoginSecretPayload {
        owner,
        repo,
        branch,
        token,
        auth_method,
        oauth_client_id,
    };
    Ok(qr::encode_encrypted_qr_payload(&secret, &meta, &key)?)
}

#[uniffi::export]
pub fn parse_encrypted_login_qr_envelope(
    raw_qr_text: String,
) -> Result<NativeQrEnvelope, NativeVaultError> {
    let env = qr::parse_envelope(&raw_qr_text)?;
    Ok(NativeQrEnvelope {
        app: env.app,
        v: env.v,
        s: env.s,
        it: env.it,
        iv: env.iv,
        ct: env.ct,
    })
}

#[uniffi::export]
pub fn decrypt_encrypted_login_qr(
    raw_qr_text: String,
    mut master_password: String,
) -> Result<NativeDecryptedQr, NativeVaultError> {
    let env = qr::parse_envelope(&raw_qr_text)?;
    let res = qr::decrypt_qr_payload(&env, &master_password);
    master_password.zeroize();
    let (payload, derived_key) = res?;
    Ok(NativeDecryptedQr {
        owner: payload.owner,
        repo: payload.repo,
        branch: payload.branch,
        token: payload.token,
        auth_method: payload.auth_method,
        oauth_client_id: payload.oauth_client_id,
        derived_key_bytes: derived_key.as_bytes().to_vec(),
    })
}
