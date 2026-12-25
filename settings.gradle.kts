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
        // pq-mobile publishes its AAR as a GitHub release file.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/armaxlab/pq-mobile/releases/download") {
                    patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("io.github.armaxlab.pq-mobile") }
        }
    }
}

rootProject.name = "doubleseal"

include(":signer", ":wallet", ":demo", ":app")
