buildscript {
    dependencies {
        constraints {
            classpath("org.bouncycastle:bcprov-jdk18on:1.85") {
                because("Keep Android build tooling on the patched provider for GHSA-cggx-vw4r-j93f")
            }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// Android lint creates detached configurations outside the plugin classpath.
// Update the provider requested by its tools before Gradle resolves those graphs.
subprojects {
    dependencies.components.all {
        allVariants {
            withDependencies {
                filter { it.group == "org.bouncycastle" && it.name == "bcprov-jdk18on" }
                    .forEach { dep -> dep.version { require("1.85") } }
            }
        }
    }
}
