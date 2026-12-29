package com.dororong.rodi.core.ui.terms

internal data class TermsPageLoad(
    val attempt: Int = 0,
    val automaticallyRetried: Boolean = false,
    val isLoading: Boolean = true,
    val error: String? = null,
    val currentUrl: String? = null,
) {
    fun started(sourceAttempt: Int, url: String?): TermsPageLoad =
        if (sourceAttempt != attempt || error != null) this
        else copy(isLoading = true, currentUrl = url)

    fun finished(sourceAttempt: Int, url: String?): TermsPageLoad =
        if (sourceAttempt != attempt || error != null || currentUrl != url) this
        else copy(isLoading = false)

    fun httpError(sourceAttempt: Int, mainFrame: Boolean): TermsPageLoad =
        if (sourceAttempt != attempt || !mainFrame || error != null) this
        else copy(isLoading = false, error = "잠시 후 다시 시도해 주세요.")

    fun transportError(sourceAttempt: Int, mainFrame: Boolean, message: String): TermsPageLoad {
        if (sourceAttempt != attempt || !mainFrame || error != null) return this
        if (!automaticallyRetried) return TermsPageLoad(attempt + 1, automaticallyRetried = true)
        return copy(isLoading = false, error = message)
    }

    fun retry(): TermsPageLoad = TermsPageLoad(attempt + 1)
}
