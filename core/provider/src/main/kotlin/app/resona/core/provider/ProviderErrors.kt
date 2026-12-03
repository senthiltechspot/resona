package app.resona.core.provider

/**
 * A short, human-useful one-liner for a network exception — class name + message, following the
 * cause chain a few links (that is where the useful bit lives, e.g. `EHOSTUNREACH (No route to
 * host)`). Truncated; carries no credentials because exception messages never contain the URL query.
 */
fun errorDetail(t: Throwable): String =
    generateSequence(t) { it.cause }
        .take(4)
        .joinToString(" ← ") { e -> e.javaClass.simpleName + (e.message?.let { ": $it" } ?: "") }
        .take(300)
