package com.gezi.downloader.ui

import com.gezi.downloader.core.LinkClassifier
import com.gezi.downloader.core.LinkKind
import com.gezi.downloader.core.PanFileEntry
import com.gezi.downloader.core.PanShareRef
import com.gezi.downloader.download.DownloadTask
import com.gezi.downloader.github.GitHubBoard
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BatchPanEntry(
    val fid: String,
    val name: String,
    val size: Long,
    val isDir: Boolean,
    val token: String,
    val relativeDir: String
) {
    fun toPanFile(): PanFileEntry =
        PanFileEntry(fid = fid, name = name, size = size, isDir = isDir, token = token, relativeDir = relativeDir)

    fun toJson(): JSONObject = JSONObject()
        .put("fid", fid)
        .put("name", name)
        .put("size", size)
        .put("isDir", isDir)
        .put("token", token)
        .put("relativeDir", relativeDir)

    companion object {
        fun fromJson(o: JSONObject): BatchPanEntry = BatchPanEntry(
            fid = o.optString("fid"),
            name = o.optString("name"),
            size = o.optLong("size"),
            isDir = o.optBoolean("isDir"),
            token = o.optString("token"),
            relativeDir = o.optString("relativeDir")
        )
    }
}

data class BatchItem(
    val id: String,
    val raw: String,
    val kind: LinkKind,
    val selected: Boolean = true,
    val panEntries: List<BatchPanEntry> = emptyList(),
    val panTouched: Boolean = false,
    val ghReleaseIndex: Int = 0,
    val ghSelectedIds: List<Long> = emptyList(),
    val ghHasManualSelection: Boolean = false
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("id", id)
            .put("raw", raw)
            .put("kind", kind.name)
            .put("selected", selected)
            .put("panTouched", panTouched)
            .put("ghReleaseIndex", ghReleaseIndex)
            .put("ghHasManualSelection", ghHasManualSelection)
        o.put("panEntries", JSONArray().apply { panEntries.forEach { put(it.toJson()) } })
        o.put("ghSelectedIds", JSONArray().apply { ghSelectedIds.forEach { put(it) } })
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): BatchItem {
            val kind = runCatching { LinkKind.valueOf(o.optString("kind", "None")) }.getOrDefault(LinkKind.None)
            val pan = mutableListOf<BatchPanEntry>()
            o.optJSONArray("panEntries")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { pan.add(BatchPanEntry.fromJson(it)) }
            }
            val gh = mutableListOf<Long>()
            o.optJSONArray("ghSelectedIds")?.let { a ->
                for (i in 0 until a.length()) gh.add(a.optLong(i))
            }
            return BatchItem(
                id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                raw = o.optString("raw"),
                kind = kind,
                selected = o.optBoolean("selected", true),
                panEntries = pan,
                panTouched = o.optBoolean("panTouched", pan.isNotEmpty()),
                ghReleaseIndex = o.optInt("ghReleaseIndex", 0),
                ghSelectedIds = gh,
                ghHasManualSelection = o.optBoolean("ghHasManualSelection", false)
            )
        }
    }
}

data class TaskEnqueueOptions(
    val threads: Int = 0,
    val connections: Int = 0,
    val dir: String = "",
    val autoClassify: Int = -1,
    val categories: String = "",
    val batchGroup: String = "",
    val batchConcurrent: Int = 0
)

fun DownloadTask.withOptions(o: TaskEnqueueOptions): DownloadTask = copy(
    threadsOverride = o.threads,
    connectionsOverride = o.connections,
    downloadDirOverride = o.dir,
    autoClassifyOverride = o.autoClassify,
    classifyCategoriesOverride = o.categories,
    batchGroup = o.batchGroup,
    batchConcurrent = o.batchConcurrent
)

data class BatchExpandedState(
    val itemId: String,
    val kind: LinkKind,
    val loading: Boolean = false,
    val error: String = "",
    val shareRef: PanShareRef? = null,
    val path: List<Pair<String, String>> = emptyList(),
    val panFiles: List<PanFileEntry> = emptyList(),
    val ghBoard: GitHubBoard? = null,
    val ghReleaseIndex: Int = 0,
    val ghSelected: Set<Long> = emptySet(),
    val ghNodeLabel: String = ""
)

object BatchLinks {
    private val urlRegex = Regex("(?:https?|ftp|sftp)://[^\\s\"'<>，。；、）】]+", RegexOption.IGNORE_CASE)
    private val githubRegex = Regex("(?:www\\.)?github\\.com/[^\\s\"'<>，。；、）】]+", RegexOption.IGNORE_CASE)
    private val shorthandRegex = Regex("^[A-Za-z0-9_.-]{1,64}/[A-Za-z0-9_.-]{1,100}$")

    private fun trimUrl(raw: String): String =
        raw.trim().trimEnd('.', ',', ';', ':', ')', ']', '}', '。', '，', '；', '、', '）', '】')

    fun extract(text: String): List<String> {
        val out = LinkedHashSet<String>()
        urlRegex.findAll(text).forEach { m ->
            val u = trimUrl(m.value)
            if (u.isNotEmpty() && LinkClassifier.classify(u) != LinkKind.None) out.add(u)
        }
        githubRegex.findAll(text).forEach { m ->
            val u = "https://" + trimUrl(m.value)
            if (LinkClassifier.classify(u) == LinkKind.GitHub) out.add(u)
        }
        text.lines().forEach { line ->
            val t = line.trim()
            if (shorthandRegex.matches(t) && LinkClassifier.classify(t) == LinkKind.GitHub) {
                out.add(t)
            }
        }
        return out.toList()
    }
}
