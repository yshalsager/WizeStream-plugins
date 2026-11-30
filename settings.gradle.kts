pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "wizestream-plugins"
include(":quranicaudio")
project(":quranicaudio").projectDir = file("plugins/quranicaudio")
include(":faqieh")
project(":faqieh").projectDir = file("plugins/faqieh")
