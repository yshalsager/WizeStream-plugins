pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "wizestream-plugins"

if (providers.gradleProperty("includeAlukah").orNull == "true") {
    include(":alukah")
    project(":alukah").projectDir = file("plugins/alukah")
}

include(":shkhudheir")
project(":shkhudheir").projectDir = file("plugins/shkhudheir")

include(":salehaf")
project(":salehaf").projectDir = file("plugins/salehaf")

include(":drosq8")
project(":drosq8").projectDir = file("plugins/drosq8")

include(":quranpedia")
project(":quranpedia").projectDir = file("plugins/quranpedia")
include(":kalelm")
project(":kalelm").projectDir = file("plugins/kalelm")
include(":binbaz")
project(":binbaz").projectDir = file("plugins/binbaz")
include(":binothaimeen")
project(":binothaimeen").projectDir = file("plugins/binothaimeen")
include(":albadr")
project(":albadr").projectDir = file("plugins/albadr")
include(":mp3quran")
project(":mp3quran").projectDir = file("plugins/mp3quran")
include(":sunnahwadeha")
project(":sunnahwadeha").projectDir = file("plugins/sunnahwadeha")
include(":shawared")
project(":shawared").projectDir = file("plugins/shawared")
include(":quranicaudio")
project(":quranicaudio").projectDir = file("plugins/quranicaudio")
include(":faqieh")
project(":faqieh").projectDir = file("plugins/faqieh")
include(":tilawatalharamain")
project(":tilawatalharamain").projectDir = file("plugins/tilawatalharamain")
