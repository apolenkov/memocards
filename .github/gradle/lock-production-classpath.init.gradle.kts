// Used by the Security Audit workflow only. Switches on dependency locking for the libraries that the application
// ships, so that "./gradlew dependencies --configuration productionRuntimeClasspath --write-locks" writes
// gradle.lockfile with their exact Maven coordinates. The build itself does not use locking.
allprojects {
    configurations.matching { it.name == "productionRuntimeClasspath" }.configureEach {
        resolutionStrategy.activateDependencyLocking()
    }
}
