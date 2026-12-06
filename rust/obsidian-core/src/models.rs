use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum VaultCategory {
    Account,
    Note,
    File,
}

impl VaultCategory {
    pub fn folder_name(self) -> &'static str {
        match self {
            VaultCategory::Account => "accounts",
            VaultCategory::Note => "notes",
            VaultCategory::File => "files",
        }
    }

    pub fn display_label(self) -> &'static str {
        match self {
            VaultCategory::Account => "Accounts",
            VaultCategory::Note => "Notes",
            VaultCategory::File => "Files",
        }
    }

    pub fn as_db_str(self) -> &'static str {
        match self {
            VaultCategory::Account => "ACCOUNT",
            VaultCategory::Note => "NOTE",
            VaultCategory::File => "FILE",
        }
    }

    pub fn from_db_str(s: &str) -> Self {
        match s.to_ascii_uppercase().as_str() {
            "ACCOUNT" => VaultCategory::Account,
            "FILE" => VaultCategory::File,
            _ => VaultCategory::Note,
        }
    }

    pub fn from_folder(folder: &str) -> Option<Self> {
        match folder.to_ascii_lowercase().as_str() {
            "accounts" => Some(VaultCategory::Account),
            "notes" => Some(VaultCategory::Note),
            "files" => Some(VaultCategory::File),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum SyncStatus {
    Synced,
    PendingPush,
    PendingDelete,
    Conflict,
}

impl SyncStatus {
    pub fn label(self) -> &'static str {
        match self {
            SyncStatus::Synced => "Synced",
            SyncStatus::PendingPush => "Pending Push",
            SyncStatus::PendingDelete => "Pending Delete",
            SyncStatus::Conflict => "Conflict",
        }
    }

    pub fn as_db_str(self) -> &'static str {
        match self {
            SyncStatus::Synced => "SYNCED",
            SyncStatus::PendingPush => "PENDING_PUSH",
            SyncStatus::PendingDelete => "PENDING_DELETE",
            SyncStatus::Conflict => "CONFLICT",
        }
    }

    pub fn from_db_str(s: &str) -> Self {
        match s.to_ascii_uppercase().as_str() {
            "SYNCED" => SyncStatus::Synced,
            "PENDING_DELETE" => SyncStatus::PendingDelete,
            "CONFLICT" => SyncStatus::Conflict,
            _ => SyncStatus::PendingPush,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum GitHubAuthMethod {
    OauthAuto,
    ManualPat,
}

impl GitHubAuthMethod {
    pub fn as_str(self) -> &'static str {
        match self {
            GitHubAuthMethod::OauthAuto => "OAUTH_AUTO",
            GitHubAuthMethod::ManualPat => "MANUAL_PAT",
        }
    }

    pub fn from_str_lossy(s: &str) -> Self {
        match s.trim().to_ascii_uppercase().as_str() {
            "OAUTH_AUTO" => GitHubAuthMethod::OauthAuto,
            _ => GitHubAuthMethod::ManualPat,
        }
    }
}

/// Wire-compatible Account payload matching Android `AccountPayload`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AccountPayload {
    pub title: String,
    pub username: String,
    pub password: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub notes: String,
    #[serde(default)]
    pub tags: Vec<String>,
    #[serde(default)]
    pub is_favorite: bool,
}

/// Wire-compatible Note payload matching Android `NotePayload`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NotePayload {
    pub title: String,
    pub content: String,
    #[serde(default)]
    pub tags: Vec<String>,
    #[serde(default)]
    pub is_favorite: bool,
}

/// Wire-compatible File payload matching Android `FilePayload`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FilePayload {
    pub title: String,
    pub file_name: String,
    pub mime_type: String,
    pub file_size_bytes: i64,
    pub base64_content: String,
    #[serde(default)]
    pub notes: String,
    #[serde(default)]
    pub tags: Vec<String>,
    #[serde(default)]
    pub is_favorite: bool,
}

/// Local SQLite entity mirroring Android `VaultEntity`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StoredVaultRecord {
    pub id: String,
    pub category: VaultCategory,
    pub encrypted_payload: String,
    pub remote_path: String,
    pub remote_sha: Option<String>,
    pub sync_status: SyncStatus,
    pub updated_at: i64,
    pub conflict_remote_payload: Option<String>,
    pub conflict_remote_sha: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DecryptedItemData {
    Account(AccountPayload),
    Note(NotePayload),
    File(FilePayload),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DecryptedVaultItem {
    pub id: String,
    pub category: VaultCategory,
    pub data: DecryptedItemData,
    pub remote_path: String,
    pub remote_sha: Option<String>,
    pub sync_status: SyncStatus,
    pub updated_at: i64,
}

impl DecryptedVaultItem {
    pub fn title(&self) -> &str {
        match &self.data {
            DecryptedItemData::Account(a) => &a.title,
            DecryptedItemData::Note(n) => &n.title,
            DecryptedItemData::File(f) => &f.title,
        }
    }

    pub fn tags(&self) -> &[String] {
        match &self.data {
            DecryptedItemData::Account(a) => &a.tags,
            DecryptedItemData::Note(n) => &n.tags,
            DecryptedItemData::File(f) => &f.tags,
        }
    }

    pub fn is_favorite(&self) -> bool {
        match &self.data {
            DecryptedItemData::Account(a) => a.is_favorite,
            DecryptedItemData::Note(n) => n.is_favorite,
            DecryptedItemData::File(f) => f.is_favorite,
        }
    }
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct PendingSyncCounts {
    pub to_push: usize,
    pub to_delete: usize,
    pub conflicts: usize,
}

impl PendingSyncCounts {
    pub fn total_pending(self) -> usize {
        self.to_push + self.to_delete + self.conflicts
    }
}

#[derive(Debug, Clone)]
pub struct SyncLogEntry {
    pub timestamp: i64,
    pub action: String,
    pub detail: String,
    pub is_error: bool,
}

#[derive(Debug, Clone)]
pub struct ConnectionCheckResult {
    pub full_name: String,
    pub is_private: bool,
    pub branch_exists: bool,
    pub message: String,
}

#[derive(Debug, Clone)]
pub struct SyncOperationResult {
    pub summary: String,
    pub pulled_or_pushed_count: usize,
    pub deleted_count: usize,
    pub conflict_count: usize,
    pub notes: Vec<String>,
}

#[derive(Clone, Default)]
pub struct GitHubRepoConfig {
    pub owner: String,
    pub repo: String,
    pub branch: String,
    pub has_token: bool,
    pub auth_method: Option<GitHubAuthMethod>,
    pub custom_oauth_client_id: String,
    pub last_sync_epoch_ms: i64,
    pub last_sync_summary: String,
}

impl GitHubRepoConfig {
    pub fn is_configured(&self) -> bool {
        !self.owner.trim().is_empty() && !self.repo.trim().is_empty() && self.has_token
    }

    pub fn repo_label(&self) -> String {
        format!(
            "@{}/{} ({})",
            self.owner.trim(),
            self.repo.trim(),
            if self.branch.trim().is_empty() {
                "main"
            } else {
                self.branch.trim()
            }
        )
    }
}

impl fmt::Debug for GitHubRepoConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("GitHubRepoConfig")
            .field("owner", &self.owner)
            .field("repo", &self.repo)
            .field("branch", &self.branch)
            .field("has_token", &self.has_token)
            .field("auth_method", &self.auth_method)
            .finish()
    }
}

#[derive(Debug, Clone)]
pub struct AppSecuritySettings {
    pub auto_lock_minutes: u32,
}

impl Default for AppSecuritySettings {
    fn default() -> Self {
        Self {
            auto_lock_minutes: 5,
        }
    }
}
