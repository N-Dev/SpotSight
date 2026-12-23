// SpotSight: names what the camera sees, on the phone.
//   core  plain Kotlin: the menus, finding and following things, reading plates, naming. Unit-tested on
//         the JVM with the real models.
//   app   the Android app: camera, ONNX Runtime, screens, storage.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "SpotSight"
include(":core", ":app")
