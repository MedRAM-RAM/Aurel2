package com.aurel.home

import java.net.URLEncoder

/** A pre-filled GitHub issue: the user reads it in the browser and sends it themselves; the app sends nothing. */
object FeedbackCore {
    const val ISSUES = "https://github.com/MedRAM-RAM/Aurel2/issues/new"

    class Device(val app: String, val android: String, val model: String, val language: String, val abi: String)

    fun issueUrl(idea: Boolean, d: Device): String {
        val title = if (idea) "Suggestion: " else "Problem: "
        val body = (if (idea) "What would you like Aurel to do?\n\n\n" else "What happened, and what did you expect?\n\n\n") +
            "---\nApp: ${d.app}\nAndroid: ${d.android}\nPhone: ${d.model}\nLanguage: ${d.language}\nCPU: ${d.abi}\n"
        return "$ISSUES?title=${enc(title)}&body=${enc(body)}"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
