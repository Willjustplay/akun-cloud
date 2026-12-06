use crate::{VaultError, VaultResult};
use aes_gcm::{
    aead::{Aead, KeyInit},
    Aes256Gcm, Nonce,
};
use base64::{engine::general_purpose::STANDARD as BASE64_STANDARD, Engine as _};
use pbkdf2::pbkdf2_hmac;
use rand::{rngs::OsRng, RngCore};
use serde::{Deserialize, Serialize};
use sha2::Sha256;
use std::fmt;
use std::time::{SystemTime, UNIX_EPOCH};
use zeroize::Zeroizing;

pub const DEFAULT_ITERATIONS: u32 = 210_000;
pub const MIN_KDF_ITERATIONS: u32 = 10_000;
pub const KDF_ALGORITHM: &str = "PBKDF2WithHmacSHA256";
pub const CIPHER_ALG: &str = "AES-256-GCM";
const KEY_LENGTH_BYTES: usize = 32;
const IV_LENGTH_BYTES: usize = 12;
const SALT_LENGTH_BYTES: usize = 32;
const CANARY_PLAINTEXT: &str = "OBSIDIAN_VAULT_KEY_VERIFIED_V1";

/// 256-bit AES master key stored inside Zeroizing memory so bytes are automatically wiped on drop.
#[derive(Clone)]
pub struct MasterKey {
    bytes: Zeroizing<[u8; KEY_LENGTH_BYTES]>,
}

impl MasterKey {
    pub fn from_bytes(raw: [u8; KEY_LENGTH_BYTES]) -> Self {
        Self {
            bytes: Zeroizing::new(raw),
        }
    }

    pub fn as_bytes(&self) -> &[u8; KEY_LENGTH_BYTES] {
        &self.bytes
    }
}

impl fmt::Debug for MasterKey {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("MasterKey([REDACTED])")
    }
}

/// Wire-compatible AES-256-GCM envelope matching Android `EncryptedEnvelope`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EncryptedEnvelope {
    #[serde(default = "default_envelope_version")]
    pub v: u32,
    #[serde(default = "default_cipher_alg")]
    pub alg: String,
    pub iv: String,
    pub ct: String,
}

fn default_envelope_version() -> u32 {
    1
}

fn default_cipher_alg() -> String {
    CIPHER_ALG.to_string()
}

/// Wire-compatible `vault_meta.json` matching Android `VaultMeta`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct VaultMeta {
    #[serde(default = "default_envelope_version")]
    pub version: u32,
    #[serde(default = "default_kdf_alg")]
    pub kdf_algorithm: String,
    #[serde(default = "default_iterations")]
    pub kdf_iterations: u32,
    pub salt_base64: String,
    pub verification_canary: EncryptedEnvelope,
    #[serde(default = "current_epoch_millis")]
    pub updated_at: i64,
}

fn default_kdf_alg() -> String {
    KDF_ALGORITHM.to_string()
}

fn default_iterations() -> u32 {
    DEFAULT_ITERATIONS
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StrengthLevel {
    Weak,
    Fair,
    Strong,
    Fortress,
}

impl StrengthLevel {
    pub fn label(self) -> &'static str {
        match self {
            StrengthLevel::Weak => "Weak",
            StrengthLevel::Fair => "Fair",
            StrengthLevel::Strong => "Strong",
            StrengthLevel::Fortress => "Fortress",
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub struct PasswordStrengthResult {
    pub entropy_bits: f64,
    pub score: f32,
    pub level: StrengthLevel,
}

pub fn current_epoch_millis() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

pub fn generate_salt() -> [u8; SALT_LENGTH_BYTES] {
    let mut salt = [0u8; SALT_LENGTH_BYTES];
    OsRng.fill_bytes(&mut salt);
    salt
}

pub fn derive_key(password: &str, salt: &[u8], iterations: u32) -> VaultResult<MasterKey> {
    if iterations < MIN_KDF_ITERATIONS {
        return Err(VaultError::Crypto(format!(
            "Unsafe KDF iteration count ({iterations})."
        )));
    }
    let mut key = Zeroizing::new([0u8; KEY_LENGTH_BYTES]);
    pbkdf2_hmac::<Sha256>(password.as_bytes(), salt, iterations, key.as_mut());
    Ok(MasterKey { bytes: key })
}

pub fn create_vault_meta(
    master_key: &MasterKey,
    salt: &[u8],
    iterations: u32,
) -> VaultResult<VaultMeta> {
    let canary = encrypt_string(CANARY_PLAINTEXT, master_key)?;
    Ok(VaultMeta {
        version: 1,
        kdf_algorithm: KDF_ALGORITHM.to_string(),
        kdf_iterations: iterations,
        salt_base64: BASE64_STANDARD.encode(salt),
        verification_canary: canary,
        updated_at: current_epoch_millis(),
    })
}

pub fn decode_salt(meta: &VaultMeta) -> VaultResult<Vec<u8>> {
    decode_base64_flexible(&meta.salt_base64)
        .map_err(|e| VaultError::Crypto(format!("Invalid vault salt: {e}")))
}

pub fn verify_key_against_meta(master_key: &MasterKey, meta: &VaultMeta) -> bool {
    decrypt_string(&meta.verification_canary, master_key)
        .map(|plain| plain == CANARY_PLAINTEXT)
        .unwrap_or(false)
}

pub fn encrypt_bytes(plaintext: &[u8], key: &MasterKey) -> VaultResult<EncryptedEnvelope> {
    let cipher = Aes256Gcm::new_from_slice(key.as_bytes())
        .map_err(|_| VaultError::Crypto("Failed to initialize AES-256-GCM cipher.".into()))?;
    let mut iv = [0u8; IV_LENGTH_BYTES];
    OsRng.fill_bytes(&mut iv);
    let nonce = Nonce::from_slice(&iv);

    let ciphertext = cipher
        .encrypt(nonce, plaintext)
        .map_err(|_| VaultError::Crypto("AES-256-GCM encryption failed.".into()))?;

    Ok(EncryptedEnvelope {
        v: 1,
        alg: CIPHER_ALG.to_string(),
        iv: BASE64_STANDARD.encode(iv),
        ct: BASE64_STANDARD.encode(ciphertext),
    })
}

pub fn decrypt_bytes(envelope: &EncryptedEnvelope, key: &MasterKey) -> VaultResult<Vec<u8>> {
    let iv = decode_base64_flexible(&envelope.iv)
        .map_err(|_| VaultError::Crypto("Invalid base64 IV in envelope.".into()))?;
    if iv.len() != IV_LENGTH_BYTES {
        return Err(VaultError::Crypto("Invalid AES-GCM IV length.".into()));
    }
    let ciphertext = decode_base64_flexible(&envelope.ct)
        .map_err(|_| VaultError::Crypto("Invalid base64 ciphertext in envelope.".into()))?;

    let cipher = Aes256Gcm::new_from_slice(key.as_bytes())
        .map_err(|_| VaultError::Crypto("Failed to initialize AES-256-GCM cipher.".into()))?;
    let nonce = Nonce::from_slice(&iv);

    cipher
        .decrypt(nonce, ciphertext.as_ref())
        .map_err(|_| VaultError::AuthFailed("Decryption failed (authentication tag mismatch).".into()))
}

pub fn encrypt_string(plaintext: &str, key: &MasterKey) -> VaultResult<EncryptedEnvelope> {
    encrypt_bytes(plaintext.as_bytes(), key)
}

pub fn decrypt_string(envelope: &EncryptedEnvelope, key: &MasterKey) -> VaultResult<String> {
    let bytes = decrypt_bytes(envelope, key)?;
    String::from_utf8(bytes)
        .map_err(|_| VaultError::Crypto("Decrypted payload is not valid UTF-8.".into()))
}

/// Decodes standard Base64 while tolerating GitHub API line breaks (`\n`, `\r`, spaces).
pub fn decode_base64_flexible(input: &str) -> VaultResult<Vec<u8>> {
    let cleaned: String = input.chars().filter(|c| !c.is_whitespace()).collect();
    BASE64_STANDARD
        .decode(cleaned)
        .map_err(|e| VaultError::Crypto(format!("Base64 decode failed: {e}")))
}

pub fn encode_base64_no_wrap(bytes: &[u8]) -> String {
    BASE64_STANDARD.encode(bytes)
}

pub fn evaluate_password_strength(password: &str) -> PasswordStrengthResult {
    if password.is_empty() {
        return PasswordStrengthResult {
            entropy_bits: 0.0,
            score: 0.0,
            level: StrengthLevel::Weak,
        };
    }

    let mut pool_size = 0usize;
    if password.chars().any(|c| c.is_lowercase()) {
        pool_size += 26;
    }
    if password.chars().any(|c| c.is_uppercase()) {
        pool_size += 26;
    }
    if password.chars().any(|c| c.is_ascii_digit()) {
        pool_size += 10;
    }
    if password.chars().any(|c| !c.is_alphanumeric()) {
        pool_size += 32;
    }
    if pool_size == 0 {
        pool_size = 26;
    }

    let char_count = password.chars().count() as f64;
    let entropy = char_count * (pool_size as f64).log2();
    let score = (entropy / 100.0).clamp(0.05, 1.0) as f32;
    let level = if entropy < 40.0 {
        StrengthLevel::Weak
    } else if entropy < 60.0 {
        StrengthLevel::Fair
    } else if entropy < 85.0 {
        StrengthLevel::Strong
    } else {
        StrengthLevel::Fortress
    };

    PasswordStrengthResult {
        entropy_bits: entropy,
        score,
        level,
    }
}

pub fn generate_password(
    length: usize,
    include_uppercase: bool,
    include_lowercase: bool,
    include_digits: bool,
    include_symbols: bool,
    exclude_ambiguous: bool,
) -> String {
    let upper = if exclude_ambiguous {
        "ABCDEFGHJKLMNPQRSTUVWXYZ"
    } else {
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    };
    let lower = if exclude_ambiguous {
        "abcdefghijkmnopqrstuvwxyz"
    } else {
        "abcdefghijklmnopqrstuvwxyz"
    };
    let digits = if exclude_ambiguous {
        "23456789"
    } else {
        "0123456789"
    };
    let symbols = "!@#$%^&*()-_=+[]{}<>?";

    let mut pools: Vec<&str> = Vec::new();
    if include_uppercase {
        pools.push(upper);
    }
    if include_lowercase {
        pools.push(lower);
    }
    if include_digits {
        pools.push(digits);
    }
    if include_symbols {
        pools.push(symbols);
    }
    if pools.is_empty() {
        pools.push(lower);
    }

    let combined: Vec<char> = pools.concat().chars().collect();
    let safe_length = length.clamp(6, 64);
    let mut chars: Vec<char> = Vec::with_capacity(safe_length);

    for pool in &pools {
        if chars.len() < safe_length {
            let pchars: Vec<char> = pool.chars().collect();
            chars.push(pchars[random_index(pchars.len())]);
        }
    }
    while chars.len() < safe_length {
        chars.push(combined[random_index(combined.len())]);
    }

    // Fisher-Yates shuffle with OsRng
    for i in (1..chars.len()).rev() {
        let j = random_index(i + 1);
        chars.swap(i, j);
    }
    chars.into_iter().collect()
}

fn random_index(bound: usize) -> usize {
    if bound <= 1 {
        return 0;
    }
    // Rejection sampling for unbiased uniform selection
    let limit = u64::MAX - (u64::MAX % (bound as u64));
    loop {
        let v = OsRng.next_u64();
        if v < limit {
            return (v % (bound as u64)) as usize;
        }
    }
}
