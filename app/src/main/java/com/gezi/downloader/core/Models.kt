package com.gezi.downloader.core

enum class PanKind {
    Quark, Uc, Aliyun, Xunlei,

    GitHub,

    Direct,

    Ftp,

    Sftp;

    companion object {
        val driveKinds: List<PanKind> = listOf(Quark, Uc, Aliyun, Xunlei)
    }
}

data class PanShareRef(
    var kind: PanKind = PanKind.Quark,
    var shareId: String = "",
    var passcode: String = "",
    var startFid: String = "0",
    var rawUrl: String = "",
    var stoken: String = ""
) {
    val hasPasscode: Boolean get() = passcode.isNotEmpty()
    override fun toString(): String = "$kind:$shareId"
}

data class PanFileEntry(
    var fid: String = "",
    var name: String = "",
    var size: Long = 0,
    var isDir: Boolean = false,
    var token: String = "",
    var directUrl: String = "",
    var md5: String = "",
    var sha1: String = "",
    var sha256: String = "",
    var relativeDir: String = ""
)

data class PanCapabilities(
    var transferFree: Boolean = false,
    var needsCaptcha: Boolean = false,
    var needsSignature: Boolean = false,
    var supportsPasscode: Boolean = true,
    var supportsSubFolder: Boolean = true,
    var requiresLogin: Boolean = true,
    var note: String = ""
)

data class PanSpaceInfo(
    var total: Long = 0,
    var used: Long = 0
)

enum class ShareProbeStatus { Unknown, Alive, Invalid }

data class ShareProbeResult(
    var status: ShareProbeStatus = ShareProbeStatus.Unknown,
    var reason: String = ""
) {
    val isAlive: Boolean get() = status == ShareProbeStatus.Alive
    val isInvalid: Boolean get() = status == ShareProbeStatus.Invalid
}

data class DownloadLink(
    var fid: String = "",
    var downloadUrl: String = "",
    var name: String = "",
    var size: Long = 0,
    var md5: String = "",
    var sha1: String = "",
    var sha256: String = "",
    var storedId: String = ""
)

data class QuarkFileEntry(
    var fid: String = "",
    var name: String = "",
    var size: Long = 0,
    var isDir: Boolean = false,
    var token: String = ""
)

enum class PendingSource { OwnDrive, ShareNoSave, ShareSaved, ShareProvider }

data class LinkTarget(
    var fid: String = "",
    var token: String = "",
    var name: String = ""
)
