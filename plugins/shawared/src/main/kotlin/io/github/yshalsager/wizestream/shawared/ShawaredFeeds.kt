/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

internal data class ShawaredFeed(val key: String, val name: String) {
    val url get() = if (key == "recent") ShawaredUrls.BASE else "shawared://feed/$key"
}

// shortcut: keep the picker offline with bundled labels; refresh when Shawared adds themes or reciters.
internal val SHAWARED_FEEDS = listOf(ShawaredFeed("recent", "Recent")) + linkedMapOf(
    "hikma" to "الحكمة",
    "zuhd" to "الزهد",
    "ghazal" to "الغزل",
    "ritha" to "الرثاء",
    "prophetic" to "المديح النبوي",
    "madh" to "المدح",
    "hamasa" to "الحماسة",
    "fakhr" to "الفخر",
    "watani" to "الوطنيات",
    "politics" to "الشعر السياسي",
    "religion" to "الشعر الديني",
    "prayer" to "الابتهال",
    "advice" to "النصيحة",
    "shawq" to "الشوق والحنين",
    "wasf" to "الوصف",
    "shakwa" to "الشكوى",
    "itab" to "العتاب",
    "apology" to "الاعتذار",
    "hija" to "الهجاء",
    "karam" to "الجود والكرم",
    "fables" to "الحكايات الشعرية",
    "didactic" to "الشعر التعليمي"
).map { (id, name) -> ShawaredFeed("theme/$id", name) } + linkedMapOf(
    "abd-al-rahman-al-humayn" to "عبد الرحمن الحمين",
    "abd-al-rahman-al-saeed" to "عبد الرحمن السعيد",
    "abd-al-rahman-al-sharafi" to "عبد الرحمن الشرفي",
    "abdullah-al-anazi" to "عبد الله العنزي",
    "ahmad-alnufais" to "أحمد النفيس",
    "hammam-adam" to "هَمّام آدم",
    "hamza-muadh" to "حمزة معاذ",
    "khalid-al-sharafi" to "خالد الشرفي",
    "khalid-ibn-hasan" to "خالد بن حسن",
    "nawaf-tarnim" to "نواف",
    "omar-al-sharafi" to "عمر الشرفي",
    "osama-al-nahari" to "أسامة النهاري",
    "osama-alwaaedh" to "أسامة الواعظ"
).map { (id, name) -> ShawaredFeed("reciter/$id", "إلقاء — $name") }
