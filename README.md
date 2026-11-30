# SPARQL Notebook for IntelliJ IDEA

Build with the Gradle wrapper to run tests and build/check the plugin ZIP. The
IDE target uses Java 25; the Foojay resolver provisions that compiler toolchain
if it is not already installed.

```sh
./gradlew test buildPlugin verifyPluginStructure
```

The ZIP is written to `build/distributions/`. Run `./gradlew runIde` to start an
isolated IntelliJ IDEA instance with the plugin installed.

Gradle uses IntelliJ IDEA 2026.3.0.1 by default. To reuse an installation of that
version, pass `-PlocalIdePath="/path/to/IntelliJ IDEA.app"` to the Gradle command.
See [the upstream compatibility baseline](docs/upstream-compatibility.md) for the
pinned notebook format and behavior this plugin targets.

## License

This project is licensed under the [MIT License](LICENSE).
