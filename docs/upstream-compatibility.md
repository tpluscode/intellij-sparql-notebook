# Upstream compatibility baseline

The compatibility reference is `zazuko/vscode-sparql-notebook` commit
`e4ca3f4ea561f41b675d18ea84f3c014bb581e45` (the `main` HEAD inspected for this
baseline). Its `LICENSE.md` identifies the project as MIT licensed. The exact
source paths and fixture provenance are recorded in
`src/test/resources/upstream/README.md`.

## Notebook format

The upstream serializer reads a JSON array of cells. Each cell has numeric
`kind` (`1` for Markdown and `2` for code), `language`, `value`, and optional
`metadata`. Code-cell metadata uses `file` for an attached `.sparql` or `.rq`
query file. The serializer writes those four known fields, pretty-printed as
JSON; it carries metadata through, but does not retain other unknown top-level
cell properties. Malformed JSON is caught and converted to an empty notebook,
which risks data loss. This plugin must instead report malformed input safely
and preserve unknown data as required by the plan.

The focused fixture is a small synthetic example of this shape. It includes a
forward-compatibility property to document the preservation requirement; that
property is not evidence that the upstream serializer itself preserves unknown
top-level fields.

## Observed workflows and semantics

- The README advertises Markdown and SPARQL cells, notebook creation/editing,
  query execution, Markdown export, linked `.sparql`/`.rq` files, remote HTTP(S)
  endpoints, and local RDF files.
- A SPARQL comment of the form `# [endpoint=...]` overrides the notebook
  connection. HTTP(S) endpoints are remote; other values are file paths. The
  resolver uses the first HTTP endpoint and can load multiple file endpoints;
  the README explicitly says not to mix the two types in one cell.
- File paths may be relative to the notebook or absolute and support glob
  patterns. The file backend reads `.ttl`, `.nt`, `.rdf`, `.trig`, and `.nq`;
  its query handlers support `SELECT`, `ASK`, `CONSTRUCT`, and `DESCRIBE`, not
  updates. It loads all local files selected by a cell into one store, retains
  named graphs from dataset syntaxes, returns SELECT/ASK as SPARQL Results JSON
  and CONSTRUCT/DESCRIBE as Turtle, and supports a
  `# [use_default_graph_as_union=true]` query option.
- Notebook-managed endpoint configuration has distinct query and optional
  update URLs and credentials. Update queries use the configured update
  endpoint; ordinary queries use the query endpoint. Upstream stores password
  values in its secret store rather than the connection configuration.
- Markdown export copies Markdown cell text and wraps SPARQL code cells in
  `sparql` fences. For linked cells it strips a leading `# from file...` line
  before exporting.
- The upstream README describes the linked-file workflow as loading the file
  into the cell and saving query-file changes when the notebook is saved. The
  implementation must verify and improve conflict handling rather than assume
  a safe external-change policy.

The upstream README is a feature guide, not a complete compatibility
specification. The behavior above is based on the pinned serializer, resolver,
endpoint implementations, and representative sample notebooks; execution and
UI parity still require focused tests in later stages.

## Build baseline

The target IDE is IntelliJ IDEA `2026.3.0.1`, which requires a Java 25 compiler
toolchain through IntelliJ Platform Gradle Plugin `2.20.1`. The host used for
baseline validation has JDK 24 only, so the Foojay resolver convention is
configured to provision JDK 25 rather than lowering the plugin's bytecode
target.

## Validation status

- `./gradlew test buildPlugin verifyPluginStructure` passes, including the
  format characterization test.
- `runIde` starts IDEA build `IU-263.7307.353` on JetBrains Runtime 25 and logs
  the custom plugin `SPARQL Notebook` version `0.1.0` as loaded.
- `verifyPlugin` is not yet validated. The task attempted to extract IDEA build
  `IU-263.8311.100`, but `rsync` failed with “No space left on device”; no
  cache or unrelated files were removed to make room.