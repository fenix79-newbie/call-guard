package com.callguard.domain

class GithubConfig(
    val owner: String,
    val repo: String,
    val branch: String,
    val path: String,
    val token: String,
) {
    fun missingField(): String? {
        if (token.isBlank()) return "token"
        if (!OWNER.matches(owner)) return "owner"
        if (!REPO.matches(repo)) return "repo"
        if (branch.isBlank() || branch.contains("..") || branch.contains(" ")) return "branch"
        if (path.isBlank() || path.contains("..") || path.startsWith("/") || path.contains(" ")) return "path"
        return null
    }

    fun isComplete(): Boolean = missingField() == null

    override fun toString(): String {
        val tokenState = if (token.isBlank()) "empty" else "set"
        return "GithubConfig(owner=$owner, repo=$repo, branch=$branch, path=$path, token=$tokenState)"
    }

    companion object {
        val OWNER = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]*$")
        val REPO = Regex("^[A-Za-z0-9._-]+$")

        fun defaults(token: String = "") = GithubConfig(
            owner = "fenix79-newbie",
            repo = "call-guard",
            branch = "main",
            path = "rules/my-blocklist.csv",
            token = token,
        )
    }
}

data class GithubFile(
    val text: String?,
    val sha: String?,
)

class GithubException(val code: String) : Exception(code)

interface GithubContentsApi {
    fun get(config: GithubConfig): GithubFile
    fun put(config: GithubConfig, csv: String, sha: String?, message: String)
}

sealed class SyncPlan {
    data object SkipUnchanged : SyncPlan()
    data class NotConfigured(val missing: String) : SyncPlan()
    data class Ready(val entries: List<BlocklistEntry>) : SyncPlan()
}

fun planSync(entries: List<BlocklistEntry>, lastSyncedHash: String?, config: GithubConfig): SyncPlan {
    if (!SyncHash.isDirty(entries, lastSyncedHash)) return SyncPlan.SkipUnchanged
    val missing = config.missingField()
    if (missing != null) return SyncPlan.NotConfigured(missing)
    return SyncPlan.Ready(entries)
}

fun commitMessage(count: Int): String =
    "chore(blocklist): sync personal blocklist ($count numbers)\n\nUpdated by CallGuard on-device."

sealed class SyncOutcome {
    data object SkippedUnchanged : SyncOutcome()
    data class NotConfigured(val missing: String) : SyncOutcome()
    data class Uploaded(val count: Int) : SyncOutcome()
    data class Pulled(val count: Int) : SyncOutcome()
    data class Failed(val code: String) : SyncOutcome()
}

class GithubSyncCoordinator(
    private val blocklist: BlocklistStore,
    private val api: GithubContentsApi,
    private val config: () -> GithubConfig,
) {
    fun syncUp(): SyncOutcome {
        val current = config()
        val entries = blocklist.snapshot()
        when (val plan = planSync(entries, blocklist.lastSyncedHash(), current)) {
            SyncPlan.SkipUnchanged -> return SyncOutcome.SkippedUnchanged
            is SyncPlan.NotConfigured -> return SyncOutcome.NotConfigured(plan.missing)
            is SyncPlan.Ready -> Unit
        }
        val remote = try {
            api.get(current)
        } catch (error: GithubException) {
            return SyncOutcome.Failed(error.code)
        } catch (_: Exception) {
            return SyncOutcome.Failed("network")
        }
        var remoteEntries = remote.text?.let { BlocklistCsv.parse(it) } ?: emptyList()
        var sha = remote.sha
        var merged = BlocklistCsv.merge(blocklist.snapshot(), remoteEntries)
        try {
            api.put(current, BlocklistCsv.render(merged), sha, commitMessage(merged.size))
        } catch (error: GithubException) {
            if (error.code != "conflict") return SyncOutcome.Failed(error.code)
            val again = try {
                api.get(current)
            } catch (retry: GithubException) {
                return SyncOutcome.Failed(retry.code)
            } catch (_: Exception) {
                return SyncOutcome.Failed("network")
            }
            remoteEntries = again.text?.let { BlocklistCsv.parse(it) } ?: emptyList()
            sha = again.sha
            merged = BlocklistCsv.merge(blocklist.snapshot(), remoteEntries)
            try {
                api.put(current, BlocklistCsv.render(merged), sha, commitMessage(merged.size))
            } catch (retry: GithubException) {
                return SyncOutcome.Failed(retry.code)
            } catch (_: Exception) {
                return SyncOutcome.Failed("network")
            }
        } catch (_: Exception) {
            return SyncOutcome.Failed("network")
        }
        blocklist.replace(merged, SyncHash.of(merged))
        return SyncOutcome.Uploaded(merged.size)
    }

    fun pull(): SyncOutcome {
        val current = config()
        val missing = current.missingField()
        if (missing != null) return SyncOutcome.NotConfigured(missing)
        val remote = try {
            api.get(current)
        } catch (error: GithubException) {
            return SyncOutcome.Failed(error.code)
        } catch (_: Exception) {
            return SyncOutcome.Failed("network")
        }
        if (remote.text == null) return SyncOutcome.Failed("not_found")
        val remoteEntries = BlocklistCsv.parse(remote.text)
        val merged = BlocklistCsv.merge(blocklist.snapshot(), remoteEntries)
        val remoteHash = SyncHash.of(remoteEntries)
        val mergedHash = SyncHash.of(merged)
        val last = if (mergedHash == remoteHash) remoteHash else blocklist.lastSyncedHash()
        blocklist.replace(merged, last)
        return SyncOutcome.Pulled(merged.size)
    }
}

object RuleUrls {
    fun isAllowed(url: String): Boolean {
        val uri = try {
            java.net.URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host ?: return false
        if (host.isBlank() || host.equals("localhost", ignoreCase = true)) return false
        return true
    }
}
