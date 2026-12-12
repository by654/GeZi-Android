package com.gezi.downloader.core

/**
 * 网盘能力的统一契约：只抽「取直链」这一条链路，不碰下载引擎。
 */
interface PanProvider {
    val kind: PanKind
    val displayName: String
    val capabilities: PanCapabilities
    val isLoggedIn: Boolean
    val accountName: String
    val accountId: String
    val avatarUrl: String
    val lastError: String

    suspend fun listShare(shareRef: PanShareRef, parentFid: String): List<PanFileEntry>

    suspend fun getShareDownloadLinks(
        shareRef: PanShareRef,
        files: List<PanFileEntry>
    ): List<DownloadLink>

    suspend fun getOwnDownloadLinks(files: List<PanFileEntry>): List<DownloadLink>

    suspend fun cleanupStored(storedIds: List<String>)

    suspend fun deleteFiles(fileIds: List<String>)

    suspend fun validate(): Pair<Boolean, String>

    suspend fun listOwnDir(parentId: String): List<QuarkFileEntry>

    suspend fun getSpace(): PanSpaceInfo

    suspend fun probeShare(shareRef: PanShareRef): ShareProbeResult
}

/** 登录态的统一结论。 */
sealed class LoginState {
    data class Ok(val nick: String) : LoginState()
    data class Expired(val reason: String) : LoginState()
    data class Unknown(val reason: String) : LoginState()
    data class NetworkUnreachable(val reason: String) : LoginState()

    val needsRelogin: Boolean
        get() = this is Expired
}
