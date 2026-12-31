use crate::crypto::{current_epoch_millis, decode_base64_flexible, encode_base64_no_wrap, VaultMeta};
use crate::models::ConnectionCheckResult;
use crate::{VaultError, VaultResult};
use serde::{Deserialize, Serialize};
use std::fmt;
use std::time::Duration;

pub const DEFAULT_VAULT_REPO: &str = "obsidian-vault-db";
pub const DEFAULT_BRANCH: &str = "main";
pub const VAULT_META_PATH: &str = "vault_meta.json";
pub const OAUTH_SCOPE: &str = "repo";
const DEVICE_GRANT_TYPE: &str = "urn:ietf:params:oauth:grant-type:device_code";
const GITHUB_API_BASE: &str = "https://api.github.com";
const GITHUB_OAUTH_BASE: &str = "https://github.com";
const USER_AGENT: &str = concat!("ObsidianVault-Rust/", env!("CARGO_PKG_VERSION"));

#[derive(Clone)]
pub struct DeviceCodeChallenge {
    pub device_code: String,
    pub user_code: String,
    pub verification_uri: String,
    pub expires_in_seconds: u64,
    pub interval_seconds: u64,
    pub expires_at_millis: i64,
}

impl fmt::Debug for DeviceCodeChallenge {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DeviceCodeChallenge")
            .field("user_code", &self.user_code)
            .field("verification_uri", &self.verification_uri)
            .field("interval_seconds", &self.interval_seconds)
            .finish()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DevicePollOutcome {
    Authorized(String),
    Pending,
    SlowDown(u64),
    Expired,
    Denied,
    Failed(String),
}

#[derive(Clone)]
pub struct ProvisionedGitHubRepo {
    pub owner: String,
    pub repo: String,
    pub branch: String,
    pub access_token: String,
    pub is_private: bool,
    pub repo_created_now: bool,
    pub has_remote_vault: bool,
    pub remote_meta_json: Option<String>,
    pub remote_meta_sha: Option<String>,
}

impl fmt::Debug for ProvisionedGitHubRepo {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ProvisionedGitHubRepo")
            .field("owner", &self.owner)
            .field("repo", &self.repo)
            .field("branch", &self.branch)
            .field("access_token", &"[REDACTED]")
            .field("is_private", &self.is_private)
            .field("repo_created_now", &self.repo_created_now)
            .field("has_remote_vault", &self.has_remote_vault)
            .finish()
    }
}

// ---- GitHub REST DTOs ----

#[derive(Debug, Deserialize)]
struct GitHubDeviceCodeResp {
    device_code: Option<String>,
    user_code: Option<String>,
    verification_uri: Option<String>,
    #[serde(default = "default_expires")]
    expires_in: u64,
    #[serde(default = "default_interval")]
    interval: u64,
    error: Option<String>,
    error_description: Option<String>,
}

fn default_expires() -> u64 {
    900
}
fn default_interval() -> u64 {
    5
}

#[derive(Debug, Deserialize)]
struct GitHubOAuthTokenResp {
    access_token: Option<String>,
    error: Option<String>,
    error_description: Option<String>,
    interval: Option<u64>,
}

#[derive(Debug, Deserialize)]
struct GitHubUserResp {
    login: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct GitHubRepoPermissions {
    #[serde(default)]
    pub push: bool,
}

#[derive(Debug, Deserialize)]
pub struct GitHubRepoResp {
    #[serde(default)]
    pub full_name: String,
    #[serde(default)]
    pub private: bool,
    #[serde(default = "default_branch_str")]
    pub default_branch: String,
    pub permissions: Option<GitHubRepoPermissions>,
}

fn default_branch_str() -> String {
    DEFAULT_BRANCH.to_string()
}

#[derive(Debug, Serialize)]
struct GitHubCreateRepoReq<'a> {
    name: &'a str,
    description: &'a str,
    private: bool,
    auto_init: bool,
}

#[derive(Debug, Deserialize)]
pub struct GitHubBranchResp {
    pub commit: GitHubBranchCommit,
}

#[derive(Debug, Deserialize)]
pub struct GitHubBranchCommit {
    pub commit: GitHubInnerCommit,
}

#[derive(Debug, Deserialize)]
pub struct GitHubInnerCommit {
    pub tree: GitHubTreeRef,
}

#[derive(Debug, Deserialize)]
pub struct GitHubTreeRef {
    pub sha: String,
}

#[derive(Debug, Deserialize)]
pub struct GitHubTreeResp {
    #[serde(default)]
    pub tree: Vec<GitHubTreeEntry>,
}

#[derive(Debug, Deserialize)]
pub struct GitHubTreeEntry {
    pub path: String,
    #[serde(rename = "type")]
    pub entry_type: String,
    pub sha: String,
}

#[derive(Debug, Deserialize)]
pub struct GitHubBlobResp {
    pub content: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct GitHubContentResp {
    pub sha: Option<String>,
    pub content: Option<String>,
}

#[derive(Debug, Serialize)]
struct GitHubPutContentReq<'a> {
    message: &'a str,
    content: String,
    branch: &'a str,
    #[serde(skip_serializing_if = "Option::is_none")]
    sha: Option<&'a str>,
}

#[derive(Debug, Deserialize)]
pub struct GitHubPutContentResp {
    pub content: Option<GitHubPutContentFile>,
}

#[derive(Debug, Deserialize)]
pub struct GitHubPutContentFile {
    pub sha: Option<String>,
}

#[derive(Debug, Serialize)]
struct GitHubDeleteContentReq<'a> {
    message: &'a str,
    sha: &'a str,
    branch: &'a str,
}

/// Pure-Rust GitHub API & OAuth Device Flow client (rustls, zero OpenSSL, zero secret logging).
#[derive(Clone)]
pub struct GitHubClient {
    agent: ureq::Agent,
    api_base: String,
    oauth_base: String,
}

impl Default for GitHubClient {
    fn default() -> Self {
        Self::new()
    }
}

impl GitHubClient {
    pub fn new() -> Self {
        Self::with_base_urls(GITHUB_API_BASE, GITHUB_OAUTH_BASE)
    }

    pub fn with_base_urls(api_base: &str, oauth_base: &str) -> Self {
        let agent = ureq::AgentBuilder::new()
            .timeout_connect(Duration::from_secs(25))
            .timeout_read(Duration::from_secs(120))
            .timeout_write(Duration::from_secs(120))
            .user_agent(USER_AGENT)
            .build();
        Self {
            agent,
            api_base: api_base.trim_end_matches('/').to_string(),
            oauth_base: oauth_base.trim_end_matches('/').to_string(),
        }
    }

    fn auth_header(token: &str) -> String {
        format!("Bearer {}", token.trim())
    }

    // ---- OAuth Device Flow ----

    pub fn request_device_code(&self, client_id: &str) -> VaultResult<DeviceCodeChallenge> {
        let clean_client_id = client_id.trim();
        if clean_client_id.is_empty() {
            return Err(VaultError::InvalidInput(
                "GitHub OAuth Client ID is not configured. Enter it under Advanced Settings."
                    .into(),
            ));
        }

        let url = format!("{}/login/device/code", self.oauth_base);
        let resp = self
            .agent
            .post(&url)
            .set("Accept", "application/json")
            .send_form(&[("client_id", clean_client_id), ("scope", OAUTH_SCOPE)]);

        let body: GitHubDeviceCodeResp = match resp {
            Ok(r) => r
                .into_json()
                .map_err(|e| VaultError::Network(format!("Invalid GitHub Device Flow JSON: {e}")))?,
            Err(ureq::Error::Status(code, _)) => {
                return Err(VaultError::Network(format!(
                    "Failed to start GitHub Sign-In (HTTP {code}). Check your OAuth App Client ID and make sure Device Flow is enabled."
                )));
            }
            Err(ureq::Error::Transport(t)) => {
                return Err(VaultError::Network(format!("Network error starting GitHub Sign-In: {t}")));
            }
        };

        if let Some(err) = body.error.as_deref().filter(|s| !s.trim().is_empty()) {
            return Err(VaultError::AuthFailed(format_oauth_error(
                Some(err),
                body.error_description.as_deref(),
            )));
        }

        let device_code = body.device_code.unwrap_or_default().trim().to_string();
        let user_code = body.user_code.unwrap_or_default().trim().to_string();
        let verification_uri = body
            .verification_uri
            .unwrap_or_default()
            .trim()
            .to_string();
        let verification_uri = if verification_uri.is_empty() {
            "https://github.com/login/device".to_string()
        } else {
            verification_uri
        };

        if device_code.is_empty() || user_code.is_empty() {
            return Err(VaultError::AuthFailed(
                "GitHub did not return a device verification code. Ensure 'Enable Device Flow' is checked in your GitHub OAuth App settings."
                    .into(),
            ));
        }

        let expires_in = body.expires_in.max(60);
        let interval = body.interval.max(5);
        Ok(DeviceCodeChallenge {
            device_code,
            user_code,
            verification_uri,
            expires_in_seconds: expires_in,
            interval_seconds: interval,
            expires_at_millis: current_epoch_millis() + (expires_in as i64 * 1000),
        })
    }

    pub fn poll_device_access_token_once(
        &self,
        client_id: &str,
        device_code: &str,
        current_interval_secs: u64,
    ) -> DevicePollOutcome {
        let url = format!("{}/login/oauth/access_token", self.oauth_base);
        let resp = self
            .agent
            .post(&url)
            .set("Accept", "application/json")
            .send_form(&[
                ("client_id", client_id.trim()),
                ("device_code", device_code),
                ("grant_type", DEVICE_GRANT_TYPE),
            ]);

        let body: GitHubOAuthTokenResp = match resp {
            Ok(r) => match r.into_json() {
                Ok(b) => b,
                Err(e) => {
                    return DevicePollOutcome::Failed(format!(
                        "Invalid authorization JSON from GitHub: {e}"
                    ))
                }
            },
            Err(ureq::Error::Status(code, _)) => {
                return DevicePollOutcome::Failed(format!(
                    "GitHub authorization polling failed (HTTP {code})."
                ));
            }
            Err(ureq::Error::Transport(t)) => {
                return DevicePollOutcome::Failed(format!("Network error during GitHub polling: {t}"));
            }
        };

        if let Some(token) = body
            .access_token
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
        {
            return DevicePollOutcome::Authorized(token.to_string());
        }

        match body.error.as_deref() {
            Some("authorization_pending") => DevicePollOutcome::Pending,
            Some("slow_down") => {
                let server_iv = body.interval.unwrap_or(0);
                let next_iv = (current_interval_secs + 5).max(server_iv).max(5);
                DevicePollOutcome::SlowDown(next_iv)
            }
            Some("expired_token") => DevicePollOutcome::Expired,
            Some("access_denied") => DevicePollOutcome::Denied,
            other => DevicePollOutcome::Failed(format_oauth_error(
                other,
                body.error_description.as_deref(),
            )),
        }
    }

    // ---- Auto-Repo Provisioning ----

    pub fn provision_auto_vault_repository(
        &self,
        access_token: &str,
        repo_name: &str,
    ) -> VaultResult<ProvisionedGitHubRepo> {
        let clean_token = access_token.trim();
        let clean_repo = if repo_name.trim().is_empty() {
            DEFAULT_VAULT_REPO
        } else {
            repo_name.trim()
        };

        // 1) Fetch authenticated username
        let user_url = format!("{}/user", self.api_base);
        let user_resp = self
            .api_get(&user_url, clean_token)
            .map_err(|(code, msg)| {
                if code > 0 {
                    VaultError::AuthFailed(format!(
                        "Unable to fetch GitHub profile (HTTP {code}). Please sign in again."
                    ))
                } else {
                    VaultError::Network(msg)
                }
            })?;
        let user: GitHubUserResp = user_resp
            .into_json()
            .map_err(|e| VaultError::Network(format!("Invalid GitHub user response: {e}")))?;
        let owner = user.login.unwrap_or_default().trim().to_string();
        if owner.is_empty() {
            return Err(VaultError::Network(
                "GitHub API returned an empty username.".into(),
            ));
        }

        // 2) Check existing repository or auto-create private one
        let mut repo_created_now = false;
        let repo_body = match self.get_repository(clean_token, &owner, clean_repo) {
            Ok(repo) => repo,
            Err((404, _)) => {
                let create_url = format!("{}/user/repos", self.api_base);
                let req = GitHubCreateRepoReq {
                    name: clean_repo,
                    description: "Encrypted ObsidianVault storage (AES-256-GCM)",
                    private: true,
                    auto_init: true,
                };
                match self.api_post_json(&create_url, clean_token, &req) {
                    Ok(r) => {
                        repo_created_now = true;
                        r.into_json::<GitHubRepoResp>().map_err(|e| {
                            VaultError::Network(format!(
                                "Repository created, but GitHub returned invalid details: {e}"
                            ))
                        })?
                    }
                    Err((422, _)) => self
                        .get_repository(clean_token, &owner, clean_repo)
                        .map_err(|_| {
                            VaultError::Network(format!(
                                "Could not create or access '{owner}/{clean_repo}' (HTTP 422)."
                            ))
                        })?,
                    Err((403, _)) => {
                        return Err(VaultError::AuthFailed(format!(
                            "Permission denied creating private repository '{clean_repo}'. Ensure the OAuth app requests 'repo' scope."
                        )));
                    }
                    Err((code, msg)) => {
                        return Err(VaultError::Network(if code > 0 {
                            format!("Failed to create private repository '{clean_repo}' (HTTP {code}).")
                        } else {
                            msg
                        }));
                    }
                }
            }
            Err((401, _)) => {
                return Err(VaultError::AuthFailed(
                    "GitHub token rejected (401). Please sign in again.".into(),
                ));
            }
            Err((403, _)) => {
                return Err(VaultError::AuthFailed(format!(
                    "Access denied checking '{owner}/{clean_repo}' (403)."
                )));
            }
            Err((code, msg)) => {
                return Err(VaultError::Network(if code > 0 {
                    format!("Failed to inspect repository '{owner}/{clean_repo}' (HTTP {code}).")
                } else {
                    msg
                }));
            }
        };

        let branch = if repo_body.default_branch.trim().is_empty() {
            DEFAULT_BRANCH.to_string()
        } else {
            repo_body.default_branch.trim().to_string()
        };

        // 3) Inspect vault_meta.json if repo already existed
        let mut has_remote_vault = false;
        let mut remote_meta_json = None;
        let mut remote_meta_sha = None;

        if !repo_created_now {
            match self.get_file_content(clean_token, &owner, clean_repo, VAULT_META_PATH, &branch) {
                Ok(content_resp) => {
                    let decoded = decode_github_base64_to_string(
                        content_resp.content.as_deref().unwrap_or(""),
                    )?;
                    if serde_json::from_str::<VaultMeta>(&decoded).is_ok() {
                        has_remote_vault = true;
                        remote_meta_json = Some(decoded);
                        remote_meta_sha = content_resp.sha;
                    }
                }
                Err((404, _)) | Err((409, _)) => {
                    has_remote_vault = false;
                }
                Err((code, msg)) => {
                    return Err(VaultError::Network(if code > 0 {
                        format!(
                            "Failed to inspect vault metadata in '{owner}/{clean_repo}' (HTTP {code})."
                        )
                    } else {
                        msg
                    }));
                }
            }
        }

        Ok(ProvisionedGitHubRepo {
            owner,
            repo: clean_repo.to_string(),
            branch,
            access_token: clean_token.to_string(),
            is_private: repo_body.private,
            repo_created_now,
            has_remote_vault,
            remote_meta_json,
            remote_meta_sha,
        })
    }

    // ---- Connection Check ----

    pub fn test_connection(
        &self,
        owner: &str,
        repo: &str,
        branch: &str,
        pat: &str,
    ) -> VaultResult<ConnectionCheckResult> {
        let clean_owner = owner.trim();
        let clean_repo = repo.trim();
        let clean_branch = if branch.trim().is_empty() {
            DEFAULT_BRANCH
        } else {
            branch.trim()
        };
        let clean_pat = pat.trim();

        if clean_owner.is_empty() || clean_repo.is_empty() || clean_pat.is_empty() {
            return Err(VaultError::InvalidInput(
                "Owner, Repository Name, and Personal Access Token are required.".into(),
            ));
        }

        let repo_body = self
            .get_repository(clean_pat, clean_owner, clean_repo)
            .map_err(|(code, msg)| map_http_error(code, msg, "Repository check"))?;

        if let Some(perms) = &repo_body.permissions {
            if !perms.push {
                return Err(VaultError::AuthFailed(
                    "Token lacks write access. Grant 'Contents: Read and write' permission.".into(),
                ));
            }
        }

        let branch_exists = self
            .get_branch(clean_pat, clean_owner, clean_repo, clean_branch)
            .is_ok();
        let privacy_note = if repo_body.private {
            "Private repo"
        } else {
            "Public repo (Private recommended!)"
        };
        let message = if branch_exists {
            format!(
                "Connected to {} ({privacy_note}) on branch '{clean_branch}'.",
                repo_body.full_name
            )
        } else {
            format!(
                "Connected to {} ({privacy_note}). Branch '{clean_branch}' is empty and will be initialized on first Push.",
                repo_body.full_name
            )
        };

        Ok(ConnectionCheckResult {
            full_name: repo_body.full_name,
            is_private: repo_body.private,
            branch_exists,
            message,
        })
    }

    // ---- Low-level GitHub Contents / Git Data API helpers ----

    pub fn get_repository(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
    ) -> Result<GitHubRepoResp, (u16, String)> {
        let url = format!("{}/repos/{owner}/{repo}", self.api_base);
        let resp = self.api_get(&url, token)?;
        resp.into_json()
            .map_err(|e| (0, format!("Invalid repository JSON: {e}")))
    }

    pub fn get_branch(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
        branch: &str,
    ) -> Result<GitHubBranchResp, (u16, String)> {
        let url = format!("{}/repos/{owner}/{repo}/branches/{branch}", self.api_base);
        let resp = self.api_get(&url, token)?;
        resp.into_json()
            .map_err(|e| (0, format!("Invalid branch JSON: {e}")))
    }

    pub fn get_recursive_tree(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
        tree_sha: &str,
    ) -> Result<GitHubTreeResp, (u16, String)> {
        let url = format!(
            "{}/repos/{owner}/{repo}/git/trees/{tree_sha}?recursive=1",
            self.api_base
        );
        let resp = self.api_get(&url, token)?;
        resp.into_json()
            .map_err(|e| (0, format!("Invalid tree JSON: {e}")))
    }

    pub fn get_git_blob(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
        file_sha: &str,
    ) -> Result<GitHubBlobResp, (u16, String)> {
        let url = format!("{}/repos/{owner}/{repo}/git/blobs/{file_sha}", self.api_base);
        let resp = self.api_get(&url, token)?;
        resp.into_json()
            .map_err(|e| (0, format!("Invalid blob JSON: {e}")))
    }

    pub fn get_file_content(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
        path: &str,
        branch: &str,
    ) -> Result<GitHubContentResp, (u16, String)> {
        let url = format!(
            "{}/repos/{owner}/{repo}/contents/{path}?ref={branch}",
            self.api_base
        );
        let resp = self.api_get(&url, token)?;
        resp.into_json()
            .map_err(|e| (0, format!("Invalid content JSON: {e}")))
    }

    pub fn put_file_content(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
        path: &str,
        branch: &str,
        message: &str,
        utf8_content: &str,
        sha: Option<&str>,
    ) -> Result<GitHubPutContentResp, (u16, String)> {
        let url = format!("{}/repos/{owner}/{repo}/contents/{path}", self.api_base);
        let req = GitHubPutContentReq {
            message,
            content: encode_base64_no_wrap(utf8_content.as_bytes()),
            branch,
            sha,
        };
        let resp = self
            .agent
            .put(&url)
            .set("Accept", "application/vnd.github+json")
            .set("X-GitHub-Api-Version", "2022-11-28")
            .set("Authorization", &Self::auth_header(token))
            .send_json(&req);

        match resp {
            Ok(r) => r
                .into_json()
                .map_err(|e| (0, format!("Invalid PUT content JSON: {e}"))),
            Err(ureq::Error::Status(code, _)) => Err((code, format!("HTTP {code}"))),
            Err(ureq::Error::Transport(t)) => Err((0, format!("Network error: {t}"))),
        }
    }

    pub fn delete_file_content(
        &self,
        token: &str,
        owner: &str,
        repo: &str,
        path: &str,
        branch: &str,
        message: &str,
        sha: &str,
    ) -> Result<(), (u16, String)> {
        let url = format!("{}/repos/{owner}/{repo}/contents/{path}", self.api_base);
        let req = GitHubDeleteContentReq {
            message,
            sha,
            branch,
        };
        let resp = self
            .agent
            .delete(&url)
            .set("Accept", "application/vnd.github+json")
            .set("X-GitHub-Api-Version", "2022-11-28")
            .set("Authorization", &Self::auth_header(token))
            .send_json(&req);

        match resp {
            Ok(_) => Ok(()),
            Err(ureq::Error::Status(code, _)) => Err((code, format!("HTTP {code}"))),
            Err(ureq::Error::Transport(t)) => Err((0, format!("Network error: {t}"))),
        }
    }

    fn api_get(&self, url: &str, token: &str) -> Result<ureq::Response, (u16, String)> {
        match self
            .agent
            .get(url)
            .set("Accept", "application/vnd.github+json")
            .set("X-GitHub-Api-Version", "2022-11-28")
            .set("Authorization", &Self::auth_header(token))
            .call()
        {
            Ok(r) => Ok(r),
            Err(ureq::Error::Status(code, _)) => Err((code, format!("HTTP {code}"))),
            Err(ureq::Error::Transport(t)) => Err((0, format!("Network error: {t}"))),
        }
    }

    fn api_post_json<T: Serialize>(
        &self,
        url: &str,
        token: &str,
        body: &T,
    ) -> Result<ureq::Response, (u16, String)> {
        match self
            .agent
            .post(url)
            .set("Accept", "application/vnd.github+json")
            .set("X-GitHub-Api-Version", "2022-11-28")
            .set("Authorization", &Self::auth_header(token))
            .send_json(body)
        {
            Ok(r) => Ok(r),
            Err(ureq::Error::Status(code, _)) => Err((code, format!("HTTP {code}"))),
            Err(ureq::Error::Transport(t)) => Err((0, format!("Network error: {t}"))),
        }
    }
}

pub fn decode_github_base64_to_string(base64_content: &str) -> VaultResult<String> {
    let bytes = decode_base64_flexible(base64_content)?;
    String::from_utf8(bytes)
        .map_err(|_| VaultError::Network("GitHub file content is not valid UTF-8.".into()))
}

pub fn map_http_error(code: u16, fallback_msg: String, action: &str) -> VaultError {
    match code {
        401 => VaultError::AuthFailed(format!(
            "{action} failed (401): Invalid or expired GitHub token."
        )),
        403 => VaultError::AuthFailed(format!(
            "{action} failed (403): Missing 'Contents: Read and write' permission or rate limit exceeded."
        )),
        404 => VaultError::Network(format!(
            "{action} failed (404): Repository, branch, or file not found. Check owner/repo spelling and token access."
        )),
        409 => VaultError::Network(format!(
            "{action} failed (409): Remote branch or file SHA conflict. Pull latest changes first."
        )),
        422 => VaultError::Network(format!(
            "{action} failed (422): Invalid file payload or SHA mismatch."
        )),
        0 => VaultError::Network(format!("{action} failed: {fallback_msg}")),
        other => VaultError::Network(format!("{action} failed with GitHub HTTP {other}.")),
    }
}

fn format_oauth_error(error: Option<&str>, description: Option<&str>) -> String {
    let clean_desc = description.unwrap_or("").trim();
    match error {
        Some("device_flow_disabled") => {
            "Device Flow is disabled on this GitHub OAuth App. Enable 'Device Flow' in GitHub Developer Settings."
                .to_string()
        }
        Some("incorrect_client_credentials") => {
            "Invalid GitHub OAuth Client ID. Verify your OAuth App Client ID in Advanced Settings."
                .to_string()
        }
        Some("unsupported_grant_type") => {
            "GitHub OAuth Device Flow grant type was rejected by server.".to_string()
        }
        other => {
            if !clean_desc.is_empty() {
                clean_desc.to_string()
            } else {
                format!("GitHub OAuth error: {}", other.unwrap_or("unknown"))
            }
        }
    }
}
