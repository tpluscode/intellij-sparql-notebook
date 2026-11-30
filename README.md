# SPARQL Notebook for IntelliJ IDEA

Use JDK 25 and the Gradle wrapper to build the plugin ZIP and check its structure.

```sh
./gradlew buildPlugin verifyPluginStructure
```

The ZIP is written to `build/distributions/`. Run `./gradlew runIde` to start an
isolated IntelliJ IDEA instance with the plugin installed.

Gradle uses IntelliJ IDEA 2026.3.0.1 by default. To reuse an installation of that
version, pass `-PlocalIdePath="/path/to/IntelliJ IDEA.app"` to the Gradle command.
