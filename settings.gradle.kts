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

rootProject.name = "TrainDriverApp"
include(":app")
// "Маршруты" — отдельное приложение (свой ярлык на экране), не часть "Ведение поезда"
// (машинист попросил разделить их на два APK, а не один хаб-экран со всеми разделами).
include(":routes")
