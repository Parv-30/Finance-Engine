# Neo4j check (task 6.1)

Checked on 2027-01-01 against section 10 and the alternatives of
[RFC 0008](../rfcs/0008-recommendations.md). Neo4j was not started for these checks; memory
was measured later, in task 6.8 (see [Memory use](#memory-use)).

## Result

Neo4j Community 5.26.35 with Java 21 is a sound choice. Three points in the RFC need
attention:

1. **Memory.** Neo4j documents **2 GB minimum** for personal use and development. The
   RFC's "whole process about 0.7 to 1 GB" has no official source. Our settings allow
   640 MB of heap and page cache, which is well below that minimum, so measure before
   relying on it.
2. **Driver version.** Spring Boot 4.2.1, which the project uses, manages Java driver
   **6.3.0**, not a 5.x driver. Neo4j lists 6.x drivers as compatible with 5.26.
3. **Download size.** The Windows zip is 140,213,903 bytes (about 140 MB), slightly under
   the RFC's "150 to 250 MB".

## Memory use

Measured on 2027-01-01 on the owner's machine: Neo4j 5.26.35 started with
`bin\neo4j console`, Temurin 21, heap 256 MB to 512 MB, page cache 128 MB. Two Java
processes run, the database and the launcher that started it.

| Moment | Database: working set / private | Launcher: working set / private |
|---|---|---|
| Idle, about 30 s after it began listening | 488 / 548 MB | 189 / 389 MB |
| Highest during the graph tests (about 40 items, many rebuilds) | 626 / 758 MB | not sampled |
| Highest during five rebuilds of 5,000 items (about 15,000 nodes and links) | 806 / 934 MB | not sampled |
| Just after those rebuilds | 729 / 861 MB | not sampled |

So the whole of Neo4j takes about **0.7 GB idle** (working set, both processes) and about
**1 GB while rebuilding a large graph**. This fits the RFC's 0.7 to 1 GB at today's size.
It is a short run, sampled every 0.5 s: not a test of long use, and below the documented
2 GB minimum.

At 5,000 items a rebuild took 1.0 to 2.7 s, reading the graph back 0.1 to 0.4 s and the
path query 0.1 to 0.5 s. One run, not a benchmark.

## Starred facts

| Claim in the RFC | Verdict | Evidence |
|---|---|---|
| 5.26 is a long-term support line | **Verified.** Released 2024-12-06, hotfixes until 2028-06-06 | [Supported versions][versions] |
| Use a newer long-term line if one exists | **None listed.** Only 5.26 and 4.4 are marked LTS; releases up to 2026.11 are not. The documentation mentions a "next LTS release in 2026" | [Supported versions][versions], [current requirements][req-current] |
| Java 21 is supported by 5.26 | **Verified.** Java 17 and 21; Neo4j recommends 21 | [5.26 requirements][req5] |
| Yearly releases (2025.x on) need 21 or later | **Verified in part.** 2025.01 lists Java 21; 2025.10 lists 21 and 25. The table read had no 2026.x row | [Current requirements][req-current] |
| Server is GPLv3 | **Verified** (GPL 3.0 or later in the build files) | [Open core FAQ][opencore], [5.26.0 parent POM][parent], `LICENSE.txt` in the installed copy |
| Java driver is Apache 2.0 | **Verified** for 6.3.0 and 5.28.5 | [Open core FAQ][opencore], [driver 6.3.0 POM][driver6], [driver 5.28.5 POM][driver5] |
| Windows zip, roughly 150 to 250 MB | **Corrected:** 140,213,903 bytes; 146 MB on disk once unzipped | The installed files |
| The driver adds a few MB through Maven | **Not verified.** The main 6.3.0 jar is 703,668 bytes; its Bolt, Netty and Reactor dependencies were not added up | [Driver jar][driverjar] |
| Whole process about 0.7 to 1 GB | **Not verified, and below the documented minimum.** Not yet measured | [5.26 requirements][req5], [memory configuration][memory] |
| Embedded test harness is a large GPL test dependency | **GPL verified, size not measured.** The harness POM has no licence section of its own and inherits GPL 3.0 or later from its parent. It depends on the whole server (`org.neo4j:neo4j`) | [Harness POM][harness], [parent POM][parent] |

## Alternatives

| Claim | Verdict |
|---|---|
| The harness costs perhaps 0.5 to 1 GB more in every build | **Not verified.** No official figure found |
| The harness ties the build to server and Java versions | The harness is released per server version, and [5.26.35 exists][harnessmeta]. It runs the server inside the test JVM, so that JVM must be one the server supports |
| Community has one user database | **Verified:** exactly one standard database, besides `system` ([database administration][dbadmin]) |
| The project's own licence is unaffected (section 10) | Talking to the server over the network without shipping it is the reasoning in the RFC. It was **not checked** and is not legal advice |

PostgreSQL only, event-by-event graph changes, Spring Data Neo4j, no fallback and model
tagging are design choices with no external fact to check.

## Settings and steps

| Item | Verdict | Evidence |
|---|---|---|
| `server.memory.heap.initial_size`, `.max_size`, `server.memory.pagecache.size` | **Verified** names and meaning. They bound heap and page cache, not the whole process | [Memory configuration][memory] |
| `dbms.usage_report.enabled=false` | **Verified.** The default is `true` | [Configuration settings][settings] |
| Listens on localhost by default | **Verified** (`server.default_listen_address`). Bolt 7687; HTTP 7474 is also on by default | [Configuration settings][settings], [ports][ports] |
| `neo4j-admin dbms set-initial-password` | **Verified.** Only before the first start; 8 characters or more | [Initial password][password] |
| `bin\neo4j console`, no Windows service needed | **Verified** | [Windows installation][windows] |

## The installed copy

Location: `D:\tools\neo4j\neo4j-community-5.26.35`, outside the repository.

- The SHA-256 of `neo4j.zip` is
  `7ccdce8ea5ff70e424afc33f9595180d4d6853c54dd1d38ff11e4479a114d867`, the same as the
  [published one][sha]
- 5.26.35 is the latest 5.26 release, dated 2026-12-08 ([deployment centre][deploy])
- `conf/neo4j.conf` already has heap 256 MB to 512 MB, page cache 128 MB and usage
  reporting off
- `data/dbms/auth.ini` exists, so an initial password appears to be set (the file was not
  opened). `logs` is empty
- The Java on the path is Temurin 21.0.8. Neo4j's Windows list names Oracle and Zulu JDK
  17 and 21, **not Temurin**, so this combination is not a documented one
  ([5.26 requirements][req5])

## Still open

- Confirm that the server starts and accepts a connection from driver 6.3.0 on this Java
  (the graph tests of task 6.8 did so)
- Check whether a newer long-term release has appeared before any upgrade
- Not checked here: whether `NEO4J_PASSWORD` is in `.env` (never opened)

[versions]: https://support.neo4j.com/s/article/115013134648-Neo4j-Supported-Versions/
[req5]: https://neo4j.com/docs/operations-manual/5/installation/requirements/
[req-current]: https://neo4j.com/docs/operations-manual/current/installation/requirements/
[opencore]: https://neo4j.com/open-core-and-neo4j/
[parent]: https://repo1.maven.org/maven2/org/neo4j/parent/5.26.0/parent-5.26.0.pom
[harness]: https://repo1.maven.org/maven2/org/neo4j/test/neo4j-harness/5.26.0/neo4j-harness-5.26.0.pom
[harnessmeta]: https://repo1.maven.org/maven2/org/neo4j/test/neo4j-harness/maven-metadata.xml
[driver6]: https://repo1.maven.org/maven2/org/neo4j/driver/neo4j-java-driver-parent/6.3.0/neo4j-java-driver-parent-6.3.0.pom
[driver5]: https://repo1.maven.org/maven2/org/neo4j/driver/neo4j-java-driver-parent/5.28.5/neo4j-java-driver-parent-5.28.5.pom
[driverjar]: https://repo1.maven.org/maven2/org/neo4j/driver/neo4j-java-driver/6.3.0/neo4j-java-driver-6.3.0.jar
[memory]: https://neo4j.com/docs/operations-manual/5/performance/memory-configuration/
[settings]: https://neo4j.com/docs/operations-manual/5/configuration/configuration-settings/
[ports]: https://neo4j.com/docs/operations-manual/5/configuration/ports/
[password]: https://neo4j.com/docs/operations-manual/5/configuration/set-initial-password/
[windows]: https://neo4j.com/docs/operations-manual/5/installation/windows/
[dbadmin]: https://neo4j.com/docs/operations-manual/5/database-administration/
[deploy]: https://neo4j.com/deployment-center/
[sha]: https://dist.neo4j.org/neo4j-community-5.26.35-windows.zip.sha256
