# Upstream fixture provenance

The format reference is `zazuko/vscode-sparql-notebook` at commit
`e4ca3f4ea561f41b675d18ea84f3c014bb581e45`:

- Serializer: `src/extension/notebook/file-io/sparql-notebook-serializer.class.ts`
- Cell type: `src/extension/notebook/file-io/raw-notebook-cell.model.ts`
- Linked-file example: `samples/external-includes.sparqlbook`
- License: upstream `LICENSE.md`, MIT, copyright © 2022 Zazuko GmbH

`characterization.sparqlbook` is a synthetic, minimal fixture based on the
serializer's documented cell shape and the linked-file sample's `metadata.file`
field. Its query text and metadata values were written for this test; it does
not copy the upstream sample contents. A `futureCellField` property is included
to state this plugin's forward-compatibility requirement, not as a claim about
upstream serializer behavior.