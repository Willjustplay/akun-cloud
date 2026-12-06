use crate::crypto::{decode_base64_flexible, encode_base64_no_wrap};
use crate::models::{
    AppSecuritySettings, GitHubAuthMethod, GitHubRepoConfig, StoredVaultRecord, SyncStatus,
    VaultCategory,
};
use crate::{VaultError, VaultResult};
use directories::ProjectDirs;
use rusqlite::{params, Connection, OptionalExtension};
use std::path::{Path, PathBuf};

/// Local encrypted SQLite vault storage + OS-protected GitHub token store.
pub struct VaultStorage {
    conn: Connection,
    data_dir: PathBuf,
}

impl VaultStorage {
    pub fn open_default() -> VaultResult<Self> {
        let dir = default_app_data_dir()?;
        Self::open_in_dir(&dir)
    }

    pub fn open_in_dir(dir: &Path) -> VaultResult<Self> {
        std::fs::create_dir_all(dir)
            .map_err(|e| VaultError::Storage(format!("Failed to create vault directory: {e}")))?;
        let db_path = dir.join("obsidian_vault.db");
        let conn = Connection::open(&db_path)
            .map_err(|e| VaultError::Storage(format!("Failed to open local vault database: {e}")))?;

        let storage = Self {
            conn,
            data_dir: dir.to_path_buf(),
        };
        storage.init_schema()?;
        Ok(storage)
    }

    pub fn data_dir(&self) -> &Path {
        &self.data_dir
    }

    fn init_schema(&self) -> VaultResult<()> {
        self.conn
            .execute_batch(
                "
                PRAGMA journal_mode = WAL;
                PRAGMA foreign_keys = ON;

                CREATE TABLE IF NOT EXISTS vault_items (
                    id TEXT PRIMARY KEY NOT NULL,
                    category TEXT NOT NULL,
                    encrypted_payload TEXT NOT NULL,
                    remote_path TEXT NOT NULL,
                    remote_sha TEXT,
                    sync_status TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    conflict_remote_payload TEXT,
                    conflict_remote_sha TEXT
                );

                CREATE TABLE IF NOT EXISTS vault_prefs (
                    key TEXT PRIMARY KEY NOT NULL,
                    value TEXT NOT NULL
                );
                ",
            )
            .map_err(|e| VaultError::Storage(format!("Failed to initialize DB schema: {e}")))?;
        Ok(())
    }

    // ---- Key-Value Preferences ----

    fn get_pref(&self, key: &str) -> VaultResult<Option<String>> {
        self.conn
            .query_row(
                "SELECT value FROM vault_prefs WHERE key = ?1",
                params![key],
                |row| row.get::<_, String>(0),
            )
            .optional()
            .map_err(|e| VaultError::Storage(format!("Failed to read pref '{key}': {e}")))
    }

    fn set_pref(&self, key: &str, value: &str) -> VaultResult<()> {
        self.conn
            .execute(
                "INSERT INTO vault_prefs (key, value) VALUES (?1, ?2)
                 ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                params![key, value],
            )
            .map_err(|e| VaultError::Storage(format!("Failed to write pref '{key}': {e}")))?;
        Ok(())
    }

    fn remove_pref(&self, key: &str) -> VaultResult<()> {
        self.conn
            .execute("DELETE FROM vault_prefs WHERE key = ?1", params![key])
            .map_err(|e| VaultError::Storage(format!("Failed to delete pref '{key}': {e}")))?;
        Ok(())
    }

    // ---- Vault Metadata ----

    pub fn get_vault_meta_json(&self) -> VaultResult<Option<String>> {
        self.get_pref("vault_meta_json")
    }

    pub fn get_vault_meta_sha(&self) -> VaultResult<Option<String>> {
        self.get_pref("vault_meta_sha")
    }

    pub fn is_vault_initialized(&self) -> VaultResult<bool> {
        Ok(self
            .get_vault_meta_json()?
            .map(|s| !s.trim().is_empty())
            .unwrap_or(false))
    }

    pub fn save_vault_meta(&self, meta_json: &str, sha: Option<&str>) -> VaultResult<()> {
        self.set_pref("vault_meta_json", meta_json)?;
        match sha {
            Some(s) if !s.trim().is_empty() => self.set_pref("vault_meta_sha", s.trim())?,
            _ => self.remove_pref("vault_meta_sha")?,
        }
        Ok(())
    }

    pub fn save_vault_meta_sha(&self, sha: &str) -> VaultResult<()> {
        self.set_pref("vault_meta_sha", sha.trim())
    }

    // ---- GitHub Config + OS-Protected Token ----

    pub fn get_github_config(&self) -> VaultResult<GitHubRepoConfig> {
        let owner = self.get_pref("gh_owner")?.unwrap_or_default();
        let repo = self.get_pref("gh_repo")?.unwrap_or_default();
        let branch = self
            .get_pref("gh_branch")?
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| "main".to_string());
        let has_token = self
            .get_pref("gh_token_protected")?
            .map(|s| !s.is_empty())
            .unwrap_or(false);
        let auth_method = self
            .get_pref("gh_auth_method")?
            .map(|s| GitHubAuthMethod::from_str_lossy(&s));
        let custom_oauth_client_id = self
            .get_pref("gh_custom_oauth_client_id")?
            .unwrap_or_default();
        let last_sync_epoch_ms = self
            .get_pref("gh_last_sync_ms")?
            .and_then(|s| s.parse::<i64>().ok())
            .unwrap_or(0);
        let last_sync_summary = self
            .get_pref("gh_last_sync_summary")?
            .unwrap_or_default();

        Ok(GitHubRepoConfig {
            owner,
            repo,
            branch,
            has_token,
            auth_method,
            custom_oauth_client_id,
            last_sync_epoch_ms,
            last_sync_summary,
        })
    }

    pub fn save_github_config(
        &self,
        owner: &str,
        repo: &str,
        branch: &str,
        token: &str,
        auth_method: GitHubAuthMethod,
    ) -> VaultResult<()> {
        let clean_branch = if branch.trim().is_empty() {
            "main"
        } else {
            branch.trim()
        };
        let protected = protect_secret_for_os(token.trim())?;
        self.set_pref("gh_owner", owner.trim())?;
        self.set_pref("gh_repo", repo.trim())?;
        self.set_pref("gh_branch", clean_branch)?;
        self.set_pref("gh_token_protected", &protected)?;
        self.set_pref("gh_auth_method", auth_method.as_str())?;
        Ok(())
    }

    pub fn get_decrypted_github_token(&self) -> VaultResult<Option<String>> {
        match self.get_pref("gh_token_protected")? {
            Some(blob) if !blob.is_empty() => Ok(Some(unprotect_secret_for_os(&blob)?)),
            _ => Ok(None),
        }
    }

    pub fn save_custom_oauth_client_id(&self, client_id: &str) -> VaultResult<()> {
        let trimmed = client_id.trim();
        if trimmed.is_empty() {
            self.remove_pref("gh_custom_oauth_client_id")
        } else {
            self.set_pref("gh_custom_oauth_client_id", trimmed)
        }
    }

    pub fn update_last_sync(&self, epoch_ms: i64, summary: &str) -> VaultResult<()> {
        self.set_pref("gh_last_sync_ms", &epoch_ms.to_string())?;
        self.set_pref("gh_last_sync_summary", summary)?;
        Ok(())
    }

    // ---- Security Settings ----

    pub fn get_security_settings(&self) -> VaultResult<AppSecuritySettings> {
        let auto_lock_minutes = self
            .get_pref("auto_lock_minutes")?
            .and_then(|s| s.parse::<u32>().ok())
            .unwrap_or(5);
        Ok(AppSecuritySettings { auto_lock_minutes })
    }

    pub fn set_auto_lock_minutes(&self, minutes: u32) -> VaultResult<()> {
        self.set_pref("auto_lock_minutes", &minutes.to_string())
    }

    // ---- Full Account & Repository Logout (matches Android `clearAllVaultAccountData`) ----

    /// Clears all local encrypted items, vault metadata, and GitHub credentials while preserving
    /// non-account preferences (`gh_custom_oauth_client_id`, `auto_lock_minutes`).
    pub fn clear_all_vault_account_data(&self) -> VaultResult<()> {
        self.clear_all_items()?;
        for key in [
            "vault_meta_json",
            "vault_meta_sha",
            "gh_owner",
            "gh_repo",
            "gh_branch",
            "gh_token_protected",
            "gh_auth_method",
            "gh_last_sync_ms",
            "gh_last_sync_summary",
        ] {
            self.remove_pref(key)?;
        }
        Ok(())
    }

    // ---- Vault Item CRUD ----

    pub fn get_all_items(&self) -> VaultResult<Vec<StoredVaultRecord>> {
        let mut stmt = self
            .conn
            .prepare(
                "SELECT id, category, encrypted_payload, remote_path, remote_sha,
                        sync_status, updated_at, conflict_remote_payload, conflict_remote_sha
                 FROM vault_items
                 ORDER BY updated_at DESC",
            )
            .map_err(|e| VaultError::Storage(format!("Failed to prepare vault query: {e}")))?;

        let rows = stmt
            .query_map([], |row| {
                let category_s: String = row.get(1)?;
                let status_s: String = row.get(5)?;
                Ok(StoredVaultRecord {
                    id: row.get(0)?,
                    category: VaultCategory::from_db_str(&category_s),
                    encrypted_payload: row.get(2)?,
                    remote_path: row.get(3)?,
                    remote_sha: row.get(4)?,
                    sync_status: SyncStatus::from_db_str(&status_s),
                    updated_at: row.get(6)?,
                    conflict_remote_payload: row.get(7)?,
                    conflict_remote_sha: row.get(8)?,
                })
            })
            .map_err(|e| VaultError::Storage(format!("Failed to read vault items: {e}")))?;

        let mut out = Vec::new();
        for item in rows {
            out.push(
                item.map_err(|e| VaultError::Storage(format!("Corrupted DB row: {e}")))?,
            );
        }
        Ok(out)
    }

    pub fn get_item_by_id(&self, id: &str) -> VaultResult<Option<StoredVaultRecord>> {
        self.conn
            .query_row(
                "SELECT id, category, encrypted_payload, remote_path, remote_sha,
                        sync_status, updated_at, conflict_remote_payload, conflict_remote_sha
                 FROM vault_items
                 WHERE id = ?1",
                params![id],
                |row| {
                    let category_s: String = row.get(1)?;
                    let status_s: String = row.get(5)?;
                    Ok(StoredVaultRecord {
                        id: row.get(0)?,
                        category: VaultCategory::from_db_str(&category_s),
                        encrypted_payload: row.get(2)?,
                        remote_path: row.get(3)?,
                        remote_sha: row.get(4)?,
                        sync_status: SyncStatus::from_db_str(&status_s),
                        updated_at: row.get(6)?,
                        conflict_remote_payload: row.get(7)?,
                        conflict_remote_sha: row.get(8)?,
                    })
                },
            )
            .optional()
            .map_err(|e| VaultError::Storage(format!("Failed to query item '{id}': {e}")))
    }

    pub fn upsert_item(&self, item: &StoredVaultRecord) -> VaultResult<()> {
        self.conn
            .execute(
                "INSERT INTO vault_items (
                    id, category, encrypted_payload, remote_path, remote_sha,
                    sync_status, updated_at, conflict_remote_payload, conflict_remote_sha
                ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
                ON CONFLICT(id) DO UPDATE SET
                    category = excluded.category,
                    encrypted_payload = excluded.encrypted_payload,
                    remote_path = excluded.remote_path,
                    remote_sha = excluded.remote_sha,
                    sync_status = excluded.sync_status,
                    updated_at = excluded.updated_at,
                    conflict_remote_payload = excluded.conflict_remote_payload,
                    conflict_remote_sha = excluded.conflict_remote_sha",
                params![
                    item.id,
                    item.category.as_db_str(),
                    item.encrypted_payload,
                    item.remote_path,
                    item.remote_sha,
                    item.sync_status.as_db_str(),
                    item.updated_at,
                    item.conflict_remote_payload,
                    item.conflict_remote_sha,
                ],
            )
            .map_err(|e| VaultError::Storage(format!("Failed to save vault item: {e}")))?;
        Ok(())
    }

    pub fn upsert_all_items(&mut self, items: &[StoredVaultRecord]) -> VaultResult<()> {
        let tx = self
            .conn
            .transaction()
            .map_err(|e| VaultError::Storage(format!("Failed to begin transaction: {e}")))?;
        for item in items {
            tx.execute(
                "INSERT INTO vault_items (
                    id, category, encrypted_payload, remote_path, remote_sha,
                    sync_status, updated_at, conflict_remote_payload, conflict_remote_sha
                ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
                ON CONFLICT(id) DO UPDATE SET
                    category = excluded.category,
                    encrypted_payload = excluded.encrypted_payload,
                    remote_path = excluded.remote_path,
                    remote_sha = excluded.remote_sha,
                    sync_status = excluded.sync_status,
                    updated_at = excluded.updated_at,
                    conflict_remote_payload = excluded.conflict_remote_payload,
                    conflict_remote_sha = excluded.conflict_remote_sha",
                params![
                    item.id,
                    item.category.as_db_str(),
                    item.encrypted_payload,
                    item.remote_path,
                    item.remote_sha,
                    item.sync_status.as_db_str(),
                    item.updated_at,
                    item.conflict_remote_payload,
                    item.conflict_remote_sha,
                ],
            )
            .map_err(|e| VaultError::Storage(format!("Failed to batch save item: {e}")))?;
        }
        tx.commit()
            .map_err(|e| VaultError::Storage(format!("Failed to commit transaction: {e}")))?;
        Ok(())
    }

    pub fn hard_delete_item(&self, id: &str) -> VaultResult<()> {
        self.conn
            .execute("DELETE FROM vault_items WHERE id = ?1", params![id])
            .map_err(|e| VaultError::Storage(format!("Failed to delete item '{id}': {e}")))?;
        Ok(())
    }

    pub fn clear_all_items(&self) -> VaultResult<()> {
        self.conn
            .execute("DELETE FROM vault_items", [])
            .map_err(|e| VaultError::Storage(format!("Failed to clear vault items: {e}")))?;
        Ok(())
    }
}

fn default_app_data_dir() -> VaultResult<PathBuf> {
    if let Some(proj) = ProjectDirs::from("com", "ObsidianVault", "ObsidianVault") {
        return Ok(proj.data_local_dir().to_path_buf());
    }
    std::env::current_dir()
        .map(|d| d.join(".obsidian-vault-data"))
        .map_err(|e| VaultError::Storage(format!("Could not determine data directory: {e}")))
}

/// Protects sensitive local tokens (GitHub OAuth / PAT) using Windows DPAPI (`CryptProtectData`)
/// on Windows, tying decryption strictly to the current logged-in Windows user account.
#[cfg(windows)]
fn protect_secret_for_os(secret: &str) -> VaultResult<String> {
    use std::ptr;
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptProtectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    let bytes = secret.as_bytes();
    let input = CRYPT_INTEGER_BLOB {
        cbData: bytes.len() as u32,
        pbData: bytes.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: ptr::null_mut(),
    };

    let ok = unsafe {
        CryptProtectData(
            &input,
            ptr::null(),
            ptr::null(),
            ptr::null(),
            ptr::null(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut output,
        )
    };
    if ok == 0 || output.pbData.is_null() {
        return Err(VaultError::Crypto(
            "Windows DPAPI failed to encrypt GitHub token.".into(),
        ));
    }

    let slice = unsafe { std::slice::from_raw_parts(output.pbData, output.cbData as usize) };
    let encoded = format!("dpapi:{}", encode_base64_no_wrap(slice));
    unsafe {
        LocalFree(output.pbData as _);
    }
    Ok(encoded)
}

#[cfg(windows)]
fn unprotect_secret_for_os(stored: &str) -> VaultResult<String> {
    use std::ptr;
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptUnprotectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    let b64 = stored
        .strip_prefix("dpapi:")
        .ok_or_else(|| VaultError::Crypto("Unsupported protected token format.".into()))?;
    let encrypted = decode_base64_flexible(b64)?;
    let input = CRYPT_INTEGER_BLOB {
        cbData: encrypted.len() as u32,
        pbData: encrypted.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: ptr::null_mut(),
    };

    let ok = unsafe {
        CryptUnprotectData(
            &input,
            ptr::null_mut(),
            ptr::null(),
            ptr::null(),
            ptr::null(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut output,
        )
    };
    if ok == 0 || output.pbData.is_null() {
        return Err(VaultError::Crypto(
            "Windows DPAPI failed to decrypt GitHub token. Please reconnect GitHub.".into(),
        ));
    }

    let slice = unsafe { std::slice::from_raw_parts(output.pbData, output.cbData as usize) };
    let text = String::from_utf8(slice.to_vec())
        .map_err(|_| VaultError::Crypto("Decrypted token is not valid UTF-8.".into()));
    unsafe {
        LocalFree(output.pbData as _);
    }
    text
}

/// Non-Windows fallback (Linux dev/CI tests): encodes token cleanly without requiring a desktop keyring daemon.
#[cfg(not(windows))]
fn protect_secret_for_os(secret: &str) -> VaultResult<String> {
    Ok(format!("local:{}", encode_base64_no_wrap(secret.as_bytes())))
}

#[cfg(not(windows))]
fn unprotect_secret_for_os(stored: &str) -> VaultResult<String> {
    let b64 = stored.strip_prefix("local:").unwrap_or(stored);
    let bytes = decode_base64_flexible(b64)?;
    String::from_utf8(bytes)
        .map_err(|_| VaultError::Crypto("Stored token is not valid UTF-8.".into()))
}
