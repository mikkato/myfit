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

rootProject.name = "myfit"

include(":app")
include(":core:model")
include(":core:data")
include(":core:nutrition")
include(":core:ui")
include(":core:catalog")
include(":core:health")
include(":core:mcp")
include(":core:inference")
include(":feature:diary")
include(":feature:scanner")
include(":feature:ai-chat")
include(":feature:settings")
include(":core:reports")
include(":feature:reports")
include(":core:charts")
include(":core:sync")
include(":core:health-huawei")
include(":core:log")
include(":core:update")
