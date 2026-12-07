# Design: PROJ-4 GML Reading: Snapshot Files, Hardened Parsing, Object Index and References

**Spec:** [spec.md](spec.md)

## A) Components
```
GmlReader (entry point: one reading pass over a snapshot)
+-- SnapshotFiles            which files, in which order, under which snapshot-relative path
+-- per file
|   +-- encoding detection   byte order mark + XML declaration -> one JDK charset, or ENCODING_ERROR
|   +-- guarded character stream (sits between the bytes and the XML parser)
|   |   +-- decodes the bytes strictly (an undecodable byte stops reading at its position)
|   |   +-- refuses a DOCTYPE before the parser ever sees it
|   |   +-- enforces the four fixed limits while the characters stream through
|   |   +-- remembers where every start tag begins (line and column)
|   |   +-- watches for thread interruption
|   +-- JDK StAX parser       well-formedness and namespaces, nothing external, no DTD
|   +-- event walker         objects, gml:identifier, identifier rules, references, void properties
+-- GmlSnapshot (the result)
    +-- file outcomes        one per file: READ, INCOMPLETE, NOT_GML_32, NOT_READ
    +-- reading problems     eight codes, sorted by file, line, column, code; counts per code
    +-- object index         lookup by gml:id (in one file or in all files)
    +-- identifier index     lookup by value, or by code space and value
    +-- references           every xlink:href, classified into seven forms, never resolved
    +-- void properties      xsi:nil="true" or empty with nilReason
```

## B) Data Model
Everything lives in memory for one reading pass only; nothing is written to disk.

- **File:** snapshot-relative path, outcome, whether a GML 3.2 element or attribute was seen.
- **Reading problem:** code, file path, line and column (where known), the limit for `LIMIT_EXCEEDED`, the first location for `DUPLICATE_GML_ID`, the `gml:id` for the two id codes. Its message is built from fixed words, the code and numbers only. Per code the first 10,000 problems are kept; counts stay exact.
- **Object:** file, line and column of its start tag, element namespace and local name, `gml:id`, member or nested, nearest enclosing object, whether the id is a valid NCName.
- **Identifier entry:** object, code space (or none), value, source (`gml:identifier` or the number of the composite rule).
- **Reference:** file, line and column of its element, element name, nearest enclosing object, the value exactly as written, its form. The resolved snapshot-relative path, the "is listed" flag and the fragment are derived from the value when asked for.
- **Void property:** file, line and column, element name, nearest enclosing object, `nilReason` (or none).

Storage is compact: objects, references and void properties are kept in columns of plain number arrays plus one string per id or value; element names are stored once each in a small name table. Lookups by `gml:id` and identifier use a hash table built from number arrays (collisions chained), not a map of lists. This keeps about 500,000 objects well below 256 MiB and the design target of 5 million objects below 1 GiB.

## C) Technical Decisions
- **A guarded character stream in front of the JDK parser.** The JDK StAX parser cannot report an undecodable byte at its exact position, cannot cap a single text node or attribute value before buffering it, and gives the end, not the start, of a start tag. A small scanner on the character stream does exactly these things while the characters pass through: it decodes strictly, counts names, attributes, depth and value lengths, refuses `<!DOCTYPE`, records start-tag positions and checks for interruption. The parser itself keeps doing what it is good at: well-formedness and namespaces.
- **Hardening twice.** The scanner stops a DOCTYPE before the parser sees it; the parser is additionally configured without DTD support, without external entities and with empty external-access lists. The JDK's default factory is used explicitly, so no other StAX implementation on the class path can change the behaviour. `xsi:schemaLocation` and `xi:include` are ordinary attributes and elements.
- **Encoding:** byte order mark first (UTF-8, UTF-16, UTF-32), then the encoding in the XML declaration, otherwise UTF-8. A byte order mark that contradicts the declaration, or a declared encoding the JDK does not know, is `ENCODING_ERROR` at line 1, column 1.
- **Positions:** lines and columns are 1-based and counted in characters (code points); CR LF and a lone CR count as one line break. Problems that the parser finds use the parser's position. A limit or encoding problem names the start of the offending construct (element, attribute, text node) or the place where decoding failed.
- **Limits** are counted on the values the parser delivers: a character or entity reference counts as the characters it stands for, CR LF as one. Element and attribute names are checked per part (prefix and local name, each at most 1,000 characters). Namespace declarations do not count as attributes. Comments and processing instructions count as text nodes for the 16 MiB limit, so that no construct can grow without bound.
- **Outcome:** a problem before the root start tag has been delivered (including a problem in the root start tag itself) gives `NOT_READ`; a problem after it gives `INCOMPLETE`. A completely read file without any element or attribute in the GML 3.2 namespace gives `NOT_GML_32` with the problem `NOT_GML_32` (no line and column); references and void properties found in it are discarded (a file without GML cannot contain objects).
- **Objects and enclosing objects:** an element with a GML 3.2 `gml:id` is an object; member = the root, or a child of a child of the root. The enclosing object of a reference or void property is the nearest object among the element itself and its ancestors.
- **Identifiers:** `gml:identifier` as a direct child of an object, value trimmed of XML whitespace. A composite rule names a property element (direct child of the object), its placeholders with the element each reads (searched anywhere inside the property, first occurrence, its own text, trimmed) and a template. A present but empty child counts as present. The same value from several rules on one object is indexed once.
- **References:** our own RFC 3986 reader, because the main code may not use `java.net` (forbidden-apis). Path segments are percent-decoded (UTF-8) to compute the resolved path; fragments are kept as written. `..` above the snapshot root, an absolute path (`/x.gml`) and a network path (`//host/x`) are `OUTSIDE_SNAPSHOT`. The query is ignored for the path. For a single-file snapshot, the root is the file's directory and only the file itself is listed.
- **Files:** for a directory snapshot exactly `CheckContext.files()`, deduplicated and sorted by code points. A listed path that is absolute, leaves the root, passes a symbolic link or is not a regular file is `NOT_READ` with `FILE_UNREADABLE` and is never opened. A single-file snapshot is read as given; its path is its file name.
- **Interruption:** checked at every parser event and every read from the file; the file channel of the JDK also aborts a blocked read. The reader then throws `InterruptedException` (never a reading problem), so the caller can tell the two apart.
- **Messages** never contain parser messages, element text or attribute values; they are composed from the code, the path, numbers and (for duplicates) the `gml:id`.

## D) Dependencies
- No new packages. JDK `java.xml` (StAX) only; `off-engine-spi` (already provided) for `CheckContext`.

## E) Backend Needed?
No. This is a library inside the plug-in JAR.

## F) Operations
- **New dependencies → health check:** none
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none

## Decision Log
- **Decision:** guarded character stream + JDK StAX | **Alternative:** a hand-written XML parser | **Trade-off:** the JDK keeps the well-formedness rules (much less own code, the stack demands JDK XML), at the price of a small lexical scanner that has to understand where tags, values, comments and CDATA begin and end (2026-12-07)
- **Decision:** materialised, compact result | **Alternative:** streaming callbacks to each check | **Trade-off:** one simple result that every check can query; memory stays bounded by compact columns, and a streaming variant can still be added for PROJ-10 if the full-size run needs it (2026-12-07)
- **Decision:** own RFC 3986 reader | **Alternative:** `java.net.URI` | **Trade-off:** `java.net` is forbidden in the main code; the reader is small and fully tested (2026-12-07)
- **Decision:** comments and processing instructions under the 16 MiB text limit | **Alternative:** no limit for them | **Trade-off:** otherwise a single huge comment could exhaust memory; real data never comes near it (2026-12-07)

## Implementation
- **Built as planned:** `GmlReader` (entry point), `SnapshotFiles`, `GmlSnapshot` (result and lookups), the records `FileResult`, `ReadingProblem`, `GmlObject`, `Identifier`, `Reference`, `VoidProperty`, the enums `FileOutcome`, `ProblemCode`, `Limit`, `ReferenceForm` and `IdentifierRule`, all in `…tn.gml`. Package-private: `EncodingDetector`, `GuardedReader` (strict decoding, DOCTYPE refusal, limits, start-tag positions, interruption), `FileParser` (StAX walker), `UriReferences` (RFC 3986), and the compact storage `IntArray`, `StringStore`, `KeyIndex`, `Interner`.
- **Storage, refined after measuring:** the first version kept strings as Java strings and large growing arrays; in a 256 MiB heap these became G1 "humongous" objects and the 100,000-link run retained 217 MiB. Now ids, identifier values and reference values live as UTF-8 in 256 KiB chunks, numbers in 256 KiB pages, files are found by ranges, and code spaces and nil reasons are numbered once: 129 MiB for the same run.
- **Encoding detection** follows XML 1.0 appendix F: UTF-16 without byte order mark is only recognised with an XML declaration; UTF-32 is supported as well.
- **Namespace declarations** do not count towards the 100 attributes; the root element of real GML usually declares many namespaces.
- **A failure to close a file** after reading changes nothing (the JDK parser closes the stream itself at the end of the document).
- **Rule children** are searched anywhere inside the property (the INSPIRE structure is `inspireId/Identifier/localId`), first occurrence wins, a present but empty child gives an empty value.
- **A directory reference** (`sub/`, `.`) is `FILE` with a path ending in `/`; the snapshot root itself is `./`.
