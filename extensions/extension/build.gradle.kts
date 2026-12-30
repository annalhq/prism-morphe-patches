extension {
    name = "extensions/prism-twitter.mpe"
}

android {
    namespace = "app.prism.integration.twitter"
}

// Compile against Function0 and use the copy already present in NewX at runtime.
configurations.configureEach {
    if (name == "releaseRuntimeClasspath") {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
}
