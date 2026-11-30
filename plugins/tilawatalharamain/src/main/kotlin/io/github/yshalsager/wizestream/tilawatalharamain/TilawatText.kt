/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.util.Locale

internal fun normalizeArabic(value: String): String = value.lowercase(Locale.ROOT)
    .replace(Regex("[\u064b-\u065f\u0670ـ]"), "")
    .replace(Regex("[إأآٱ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
    .replace(Regex("[^\\w\u0600-\u06ff]+"), " ").trim()
