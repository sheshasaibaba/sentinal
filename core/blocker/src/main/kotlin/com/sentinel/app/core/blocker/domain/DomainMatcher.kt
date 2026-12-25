package com.sentinel.app.core.blocker.domain

import java.net.IDN
import java.util.Locale

/**
 * Immutable pre-compiled domain rule table enabling O(label count) hash lookups
 * on the hot DNS/Accessibility paths with near-zero per-query allocations.
 */
class CompiledDomainRules internal constructor(
    internal val exactOrSubdomain: Set<String>,
    internal val strictSubdomainOnly: Set<String>,
    internal val adultIndex: BinaryDomainHashIndex? = null,
) {
    fun isEmpty(): Boolean =
        exactOrSubdomain.isEmpty() && strictSubdomainOnly.isEmpty() && (adultIndex == null || adultIndex.size == 0)

    companion object {
        val EMPTY = CompiledDomainRules(emptySet(), emptySet(), null)
    }
}

/**
 * Pure domain matcher supporting exact apex rules (which also block subdomains)
 * and explicit wildcard rules such as `*.reddit.com`.
 */
object DomainMatcher {

    fun normalize(raw: String): String {
        val stripped = raw.trim()
            .lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringAfterLast("@")
            .substringBefore(":")
            .trim('.')
        if (stripped.isEmpty()) return ""
        val hasNonAscii = stripped.any { it.code > 127 }
        return if (hasNonAscii) {
            runCatching { IDN.toASCII(stripped).lowercase(Locale.ROOT) }.getOrDefault(stripped)
        } else {
            stripped
        }
    }

    fun compile(
        blockedPatterns: Collection<String>,
        adultIndex: BinaryDomainHashIndex? = null,
    ): CompiledDomainRules {
        if (blockedPatterns.isEmpty() && (adultIndex == null || adultIndex.size == 0)) {
            return CompiledDomainRules.EMPTY
        }
        val exact = HashSet<String>(blockedPatterns.size)
        val strict = HashSet<String>()
        for (rawPattern in blockedPatterns) {
            val pattern = normalize(rawPattern)
            if (pattern.isEmpty()) continue
            if (pattern.startsWith("*.")) {
                val base = pattern.removePrefix("*.")
                if (base.isNotEmpty()) strict.add(base)
            } else {
                exact.add(pattern)
            }
        }
        return CompiledDomainRules(
            exactOrSubdomain = exact,
            strictSubdomainOnly = strict,
            adultIndex = adultIndex,
        )
    }

    fun isBlocked(host: String, compiled: CompiledDomainRules): Boolean {
        if (compiled.isEmpty()) return false
        val cleanHost = normalize(host)
        if (cleanHost.isEmpty()) return false

        if (cleanHost in compiled.exactOrSubdomain) return true

        var dotIdx = cleanHost.indexOf('.')
        while (dotIdx != -1 && dotIdx + 1 < cleanHost.length) {
            val suffix = cleanHost.substring(dotIdx + 1)
            if (suffix in compiled.exactOrSubdomain || suffix in compiled.strictSubdomainOnly) {
                return true
            }
            dotIdx = cleanHost.indexOf('.', dotIdx + 1)
        }
        return compiled.adultIndex?.containsDomainOrSuffix(cleanHost) == true
    }

    fun isBlocked(host: String, blockedPatterns: Set<String>): Boolean {
        val cleanHost = normalize(host)
        if (cleanHost.isEmpty() || blockedPatterns.isEmpty()) return false

        for (rawPattern in blockedPatterns) {
            if (matchesPattern(cleanHost, rawPattern)) {
                return true
            }
        }
        return false
    }

    fun matchesPattern(rawHost: String, rawPattern: String): Boolean {
        val host = normalize(rawHost)
        val pattern = normalize(rawPattern)
        if (host.isEmpty() || pattern.isEmpty()) return false

        return if (pattern.startsWith("*.")) {
            val baseDomain = pattern.removePrefix("*.")
            if (baseDomain.isEmpty()) return false
            host.endsWith(".$baseDomain")
        } else {
            host == pattern || host.endsWith(".$pattern")
        }
    }
}
