package com.androidblocker.serious.core.blocker.domain

/**
 * Pure domain matcher supporting exact apex rules (which also block subdomains)
 * and explicit wildcard rules such as `*.reddit.com`.
 */
object DomainMatcher {

    fun normalize(raw: String): String {
        return raw.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore(":")
            .trimEnd('.')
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
