# SPARQL Notebook for IntelliJ IDEA

Build with the Gradle wrapper to run tests and build/check the plugin ZIP. The
IDE target uses Java 25; the Foojay resolver provisions that compiler toolchain
if it is not already installed.

```sh
./gradlew test buildPlugin verifyPluginStructure
```

The ZIP is written to `build/distributions/`. Run `./gradlew runIde` to start an
isolated IntelliJ IDEA instance with the plugin installed.

## Continuous integration

GitHub Actions runs tests, builds the plugin ZIP, and verifies its structure on
pushes, pull requests, and manual dispatches. Successful runs upload the ZIP as
a workflow artifact; release and Marketplace publishing are not part of this CI
workflow yet.

Gradle uses IntelliJ IDEA 2026.3.0.1 by default. To reuse an installation of that
version, pass `-PlocalIdePath="/path/to/IntelliJ IDEA.app"` to the Gradle command.
See [the upstream compatibility baseline](docs/upstream-compatibility.md) for the
pinned notebook format and behavior this plugin targets.

## Notebook editing

Open a `.sparqlbook` file to use the notebook editor. Add Markdown or SPARQL
cells, edit their contents, reorder or remove them, then save with the IDE's
normal save command. Linked `.sparql` and `.rq` files are loaded relative to the
notebook (or from an absolute path); **Link query** opens a file picker starting
at the notebook's directory, and you can also drop a query file onto a SPARQL cell.
Edits synchronize between linked query files and notebook cells through their IDE
documents. If both sides changed since the last synchronization—or they differ
when reopened—the IDE merge dialog lets you resolve the conflict; canceling leaves
both versions intact. Multiple cells linked to the same query must have identical
contents before they can synchronize. Save the notebook and query documents with
the IDE's normal save command. **Export Markdown** writes a same-basename `.md`
file beside the notebook; replacing an existing export requires confirmation and
is blocked if that file has unsaved IDE edits. Invalid notebook JSON is reported
without replacing its contents; use the adjacent raw-text editor tab to inspect
or repair it.

To exercise a genuine merge, close both the notebook and linked-query tabs in the
IDE. In an external editor, change the linked query file and the linked cell's
`value` in the notebook JSON to different contents, then reopen the notebook.
While the notebook editor is open, edits normally propagate immediately and
therefore do not create a conflict.

## Remote connections

Configure remote connections under **Settings | Tools | SPARQL Notebook**. Each
connection has a required HTTP(S) query endpoint, an optional update endpoint,
and an optional username. Passwords are stored in the IDE Password Safe, keyed
by a stable connection ID; endpoint URLs containing credentials are rejected.
**Test Connection** sends a non-mutating `ASK {}` request to the query endpoint,
using the current form values and pending or saved credentials. A valid `false`
ASK result still means the endpoint responded successfully; the update endpoint
is not tested. Redirects are not followed to avoid forwarding credentials to a
different URL. Use HTTPS when sending credentials; plain HTTP does not encrypt
them in transit. Notebook query and update execution are not available yet.

## License

This project is licensed under the [MIT License](LICENSE).
