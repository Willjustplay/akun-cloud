package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GitHubRepoResponse(
    val id: Long = 0,
    val name: String = "",
    @Json(name = "full_name") val fullName: String = "",
    val private: Boolean = true,
    @Json(name = "default_branch") val defaultBranch: String = "main",
    val permissions: GitHubRepoPermissions? = null
)

@JsonClass(generateAdapter = true)
data class GitHubRepoPermissions(
    val admin: Boolean = false,
    val push: Boolean = false,
    val pull: Boolean = false
)

@JsonClass(generateAdapter = true)
data class GitHubBranchResponse(
    val name: String = "",
    val commit: GitHubBranchCommit? = null
)

@JsonClass(generateAdapter = true)
data class GitHubBranchCommit(
    val sha: String = "",
    val commit: GitHubInnerCommit? = null
)

@JsonClass(generateAdapter = true)
data class GitHubInnerCommit(
    val tree: GitHubTreeRef? = null
)

@JsonClass(generateAdapter = true)
data class GitHubTreeRef(
    val sha: String = ""
)

@JsonClass(generateAdapter = true)
data class GitHubRecursiveTreeResponse(
    val sha: String = "",
    val tree: List<GitHubTreeEntry> = emptyList(),
    val truncated: Boolean = false
)

@JsonClass(generateAdapter = true)
data class GitHubTreeEntry(
    val path: String = "",
    val mode: String = "",
    val type: String = "",
    val sha: String = "",
    val size: Long? = null
)

@JsonClass(generateAdapter = true)
data class GitHubContentResponse(
    val name: String = "",
    val path: String = "",
    val sha: String = "",
    val size: Long = 0,
    val content: String? = null,
    val encoding: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubBlobResponse(
    val sha: String = "",
    val content: String = "",
    val encoding: String = "base64",
    val size: Long = 0
)

@JsonClass(generateAdapter = true)
data class GitHubPutContentRequest(
    val message: String,
    val content: String,
    val branch: String,
    val sha: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubPutContentResponse(
    val content: GitHubContentMeta? = null
)

@JsonClass(generateAdapter = true)
data class GitHubContentMeta(
    val path: String = "",
    val sha: String = ""
)

@JsonClass(generateAdapter = true)
data class GitHubDeleteContentRequest(
    val message: String,
    val sha: String,
    val branch: String
)
