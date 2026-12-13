package com.gezi.downloader.core

/** 支持的下载来源种类。 */
enum class PanKind {
    Quark, Uc, Aliyun, Xunlei,

    /**
     * GitHub 不是网盘，但它复用同一套分片下载引擎与任务面板，
     * 因此也占一个「来源」种类（无账号、无登录、无转存）。
     */
    GitHub;

    companion object {
        /** 需要账号登录的网盘：登录页、设置页、侧栏只应遍历这些，不能把 GitHub 混进去。 */
        val driveKinds: List<PanKind> = listOf(Quark, Uc, Aliyun, Xunlei)
    }
}

/** 从分享链接/文案里解析出来的引用。 */
data class PanShareRef(
    var kind: PanKind = PanKind.Quark,
    var shareId: String = "",
    var passcode: String = "",
    var startFid: String = "0",
    var rawUrl: String = "",
    /**
     * 本次解析会话的 stoken。
     * 🚨 必须复用同一份：列表接口下发的文件 token（share_fid_token）与该 stoken 绑定，
     * 重新 getStoken 换一份再拿去转存会得到 41020「转存文件token校验异常」。
     */
    var stoken: String = ""
) {
    val hasPasscode: Boolean get() = passcode.isNotEmpty()
    override fun toString(): String = "$kind:$shareId"
}

/** 统一后的文件条目。 */
data class PanFileEntry(
    var fid: String = "",
    var name: String = "",
    var size: Long = 0,
    var isDir: Boolean = false,
    var token: String = "",
    var directUrl: String = "",
    var md5: String = "",
    var sha1: String = "",
    var sha256: String = ""
)

/** 各网盘的能力差异。 */
data class PanCapabilities(
    var transferFree: Boolean = false,
    var needsCaptcha: Boolean = false,
    var needsSignature: Boolean = false,
    var supportsPasscode: Boolean = true,
    var supportsSubFolder: Boolean = true,
    var requiresLogin: Boolean = true,
    var note: String = ""
)

/** 网盘容量信息。 */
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

/** 取直链接口返回的单条记录。 */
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

/** 目录/文件条目（全应用统一）。 */
data class QuarkFileEntry(
    var fid: String = "",
    var name: String = "",
    var size: Long = 0,
    var isDir: Boolean = false,
    var token: String = ""
)

/** 一条未完成任务的来源类型。 */
enum class PendingSource { OwnDrive, ShareNoSave, ShareSaved, ShareProvider }

/** 取链目标。 */
data class LinkTarget(
    var fid: String = "",
    var token: String = "",
    var name: String = ""
)
