# callgraph-maven-plugin

Call-chain context for LLMs and people who work on a Java Maven project. It answers "who calls
this, what does it call, how does execution get here, where did this exception start" from two
sources, written as Markdown in one format.

The plugin has **three goals**:

| Goal | What it does |
|---|---|
| `callgraph:static` | Static analysis of the **whole project**: the call graph of everything compiled, from bytecode. |
| `callgraph:dynamic` | Dynamic analysis of **the tests you give on the Maven command line**: runs them with a recorder attached and reports the calls they made. |
| `callgraph:query` | Pulls **call stacks** (and callees, callers, paths, trees) of a method from the data the other two wrote. This is the goal an LLM uses. |

| | Static | Dynamic |
|---|---|---|
| Source | bytecode of all compiled modules (WALA) | calls recorded while your tests run (Kieker + AspectJ) |
| Shows | every direct call that exists in the code, call stacks, libraries with versions, thread entry methods | what the tests executed: counts, times, exceptions, libraries with versions |
| Misses | reflection, injection, RPC, callbacks from libraries | everything the tests did not run, JDK and native code |
| Output | `target/callgraph/static/` | `<module>/target/callgraph/dynamic/` |

Everything else is a parameter (`-Dcallgraph.*`, see the tables below). Two parameters work on both
analysis goals: `callgraph.dryRun=true` shows what would happen and changes nothing.

## Requirements

- Maven 3.9+ running on **Java 21** (the plugin runs inside Maven). The tests of the analyzed
  project may run on another JDK; the integration tests cover 11, 17 and 21.
- For dynamic analysis the project's class files must be readable by the AspectJ weaver. The plugin
  ships AspectJ 1.9.22.1 as the agent, which reads class files up to Java 22; the goal warns when
  the classes are newer, and `-Dcallgraph.weaverJar` takes a newer weaver (see
  [Known limitations](#known-limitations)).
- The dependencies of the recorder are pinned in the pom, nothing is left to transitive
  resolution: `org.aspectj:aspectjweaver` 1.9.22.1 (the agent), `net.kieker-monitoring:kieker`
  1.15.2 (the plain jar, not the `aspectj` one, which bundles an old AspectJ) with the two
  libraries its pom names, `org.slf4j:slf4j-api` 1.7.30 and `org.jctools:jctools-core` 3.3.0. The
  plugin takes their jars from its own resolved dependencies and puts them on the test classpath.

## Install (local, not published)

```bash
make install           # build, run the unit tests, install into ~/.m2
make enable-prefix     # optional, once: lets you type  mvn callgraph:...  (adds a pluginGroup to ~/.m2/settings.xml, keeps a backup)
make cli               # optional: cli/target/callgraph-cli-VERSION.jar, the same queries without starting Maven
make help              # all targets
```

The short name `callgraph:static` only works after `make enable-prefix`: Maven looks for a plugin
by its prefix only in the groups listed in `pluginGroups`, and `local.callgraph` is not one of them
until then (without it Maven says "No plugin found for prefix 'callgraph'"). The full name always
works, and all examples below use it:
`mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:<goal>` with the goal `static`, `dynamic`
or `query`. The version is the one of `make install` (`0.1.0-SNAPSHOT`).

## Use in a real project

Run Maven in the project you want to analyze; nothing has to change in its poms.

**Check that it works** (analyzes nothing, writes nothing; needs the compiled classes of the project):

```bash
mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:static -Dcallgraph.dryRun=true
```

It prints how many class folders and library jars it would analyze. Without `-Dcallgraph.dryRun=true`
it does the analysis. The same flag works on `dynamic`.

**Dynamic: the tests you give**

```bash
mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:dynamic -pl my-module -Dtest=MyServiceTest
```

- It runs the tests of `my-module` selected by `-Dtest` (all tests of the module without it), in a
  second Maven started in the module that receives your `-D` properties, `-o`, `-s` and `-P`, with
  the recorder added to the `argLine` of the test JVM. A project that sets its own `<argLine>` must
  include `@{argLine}` (or `${argLine}`).
- `callgraph.includes` lists the packages to measure as AspectJ patterns, comma separated. The
  default is `com.dremio..*` plus Calcite and Arrow, so **set it for your own project**:
  `-Dcallgraph.includes='com.acme..*'`.
- `callgraph.phase=verify` runs integration tests too. Failing tests do not fail the build by
  default, so their calls and exceptions are reported (`callgraph.failOnTestFailure=true` changes
  that).
- Each run replaces `target/callgraph/dynamic` of the module.
- Result: `target/callgraph/dynamic/report/INDEX.md` (start here), one `<package>/<Test>.md` per
  test class, `THREADS.md` for work on threads the tests did not start, and the raw recordings.

**Static: everything compiled**

```bash
MAVEN_OPTS=-Xmx16g mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:static
```

- Run it in the folder that contains the modules; it scans every `target/classes` below it, so the
  project must be compiled.
- `callgraph.mode=short` (default) is the fast pass over the call sites of every method.
  `callgraph.mode=full` is the class hierarchy call graph: more detailed, much slower, and it can
  fail on lambda call sites.
- `callgraph.pullDependencies=true` resolves (downloads if needed) the dependencies of every module
  and writes them to `target/classpath.txt`, which the analysis reads for library calls and
  versions. Without it existing `classpath.txt` files are used. It works on the modules of the
  Maven build, so do not use `-N` with it.
- The call stacks in the class reports are set with `callgraph.stack.count` (default 10, 0 = off),
  `callgraph.stack.depth` (default 10) and `callgraph.stack.steps` (default 20000); `-1` means no
  bound.
- Result: `target/callgraph/static/report/` (`INDEX.md`, `MODULES.md`, `THREADS.md`, one file per
  class with calls, callers, call stacks and library versions) and `raw/index.tsv`.

**Query: pull the call stacks**

```bash
mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:query -Dcallgraph.method='MyService#total'
mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:query -Dcallgraph.source=dynamic -Dcallgraph.method='MyService#total' -Dcallgraph.only=com.acme
mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:query -Dcallgraph.command=callees -Dcallgraph.method='MyService#total' -Dcallgraph.depth=3
```

By default it prints the call stacks that reach the method, from the static data. The same queries
run without Maven with the runnable jar (`make cli`), which starts much faster:

```bash
java -jar cli/target/callgraph-cli-0.1.0-SNAPSHOT.jar static stacks 'MyService#total' --depth 8
java -jar cli/target/callgraph-cli-0.1.0-SNAPSHOT.jar dynamic tree 'MyService#total' --module-dir my-module --only com.acme
```

The jar logs through SLF4J with Logback (`cli/src/main/resources/logback.xml`: messages on stderr,
message only). The query results go to stdout, so they can be piped. In the plugin the same messages
reach Maven's own logger.


**Example: a Dremio checkout** (run in the repository root with the Maven wrapper)

```bash
# 1. static analysis of the compiled modules; add MAVEN_OPTS for a big code base
MAVEN_OPTS=-Xmx24g ./mvnw -N local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:static

# 2. the same, only to see what would be analyzed
./mvnw -N local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:static -Dcallgraph.dryRun=true

# 3. dynamic: run one test with the recorder and write the reports and the log files
./mvnw local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:dynamic -pl oss/sabot/kernel -Dtest=TestRollupCorrelatedSubquery -Dcallgraph.argLineProperty=surefire.extra-args -Dcallgraph.logs.level=DEBUG

# 4. several test classes of a package, one report and one .log per class
./mvnw local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:dynamic -pl oss/sabot/kernel -Dtest=TestCorrelation,GroupingTest,GroupSetTest -Dcallgraph.argLineProperty=surefire.extra-args

# 5. call stacks of a method from the recording (the module path is relative to the root)
./mvnw local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:query -Dcallgraph.source=dynamic -Dcallgraph.module=oss/sabot/kernel -Dcallgraph.method='Pipeline#executeStage$' -Dcallgraph.command=tree -Dcallgraph.only=com.dremio,org.apache.calcite -Dcallgraph.thrownOnly=true
```

- `-N` keeps Maven on the root project, which is enough for `static` (it reads the `target/classes`
  below the root itself). Do not combine `-N` with `-Dcallgraph.pullDependencies=true`.
- `-Dcallgraph.argLineProperty=surefire.extra-args` is needed on Dremio: its surefire `argLine` is
  built from that property and ignores `-DargLine`.
- The modules the tested module depends on must be installed in `~/.m2` (the tests run in a second
  Maven that builds only that module).
- Results: `oss/sabot/kernel/target/callgraph/dynamic/report/INDEX.md` (start here, with the link to
  each class's `.log`), `target/callgraph/static/report/` for the static analysis.

### Parameters

| Goal | Parameter (`-D`) | Default | Meaning |
|---|---|---|---|
| `static`, `dynamic` | `callgraph.dryRun` | false | show what would happen, change nothing |
| `dynamic` | `callgraph.phase` | `test` | the phase that runs the tests (`verify` for integration tests) |
| | `callgraph.includes` / `callgraph.excludes` | Dremio, Calcite, Arrow / generated code | AspectJ patterns to measure |
| | `callgraph.failOnTestFailure` | false | failing tests fail the build |
| | `callgraph.logs.level` | INFO | log events of the tests are written to a `.log` file per test class: the smallest level kept (`ERROR`, `WARN`, `INFO`, `DEBUG`, `TRACE`), or `OFF` for none |
| | `callgraph.weaverJar` | AspectJ 1.9.22.1, shipped | an `aspectjweaver.jar` to use as the agent instead, for classes newer than Java 22 |
| | `callgraph.argLineProperty` | argLine | the property that carries the recorder flags into the test JVM; set it when the pom's surefire argLine is built from another property and ignores `-DargLine` (Dremio: `-Dcallgraph.argLineProperty=surefire.extra-args`) |
| | `callgraph.addOpens` | true | adds `--add-opens java.base/java.lang=ALL-UNNAMED`, which the weaver needs on Java 17+; false for Java 8 test JVMs |
| | `callgraph.queueSize` | 200000 | queue between measured threads and the writer |
| | `callgraph.includeOther` | false | also write reports for entry classes that are not tests |
| | `callgraph.maxDepth` / `callgraph.maxLines` | 12 / 300 | depth of trees; lines per report, shared by the entry methods |
| | `callgraph.hide` | getters of generated code | regex of methods left out of the trees |
| `static` | `callgraph.mode` | `short` | `short` or `full` |
| | `callgraph.pullDependencies` | false | resolve dependencies of every module into `target/classpath.txt` |
| | `callgraph.stack.count` / `.depth` / `.steps` | 10 / 10 / 20000 | call stacks per method; -1 = no bound, count 0 = off |
| | `callgraph.prefix` / `callgraph.exclude` | `com.dremio` / `\.legacy\.\|\.proto\.` | classes to analyze |
| | `callgraph.libraries` | Calcite, Arrow, Hadoop, Iceberg, Parquet, Hive | class name prefixes of the libraries whose calls are kept, with their version (needs the dependencies, see `pullDependencies`) |
| | `callgraph.root` / `callgraph.outputDirectory` | folder Maven started in / `target/callgraph/static` | what to analyze, where to write |
| `query` | `callgraph.method` | required | the method, a regex on ids like `com.acme.MyService#total` |
| | `callgraph.source` | `static` | `static` or `dynamic` |
| | `callgraph.command` | `stacks` | static: `stacks`, `callees`, `callers`, `list`, `path` (with `callgraph.to`); dynamic: `stacks`, `tree` |
| | `callgraph.depth` / `callgraph.max` | tool default | most frames or levels / most stacks printed; -1 = no bound |
| | `callgraph.only` | all | dynamic: id prefixes to keep, for example `com.acme` |
| | `callgraph.thrownOnly` | false | dynamic `tree`: only the branches that lead to a frame that threw an exception, with their parents |
| | `callgraph.index` / `callgraph.module` | `target/callgraph/static/raw/index.tsv` / folder Maven started in | which static index / dynamic module to read |

## Use with an LLM

[skill/SKILL.md](skill/SKILL.md) is the text an LLM needs: the three goals, how to read a call line
(`xN`, `[time]`, `{library}`, `!! threw`), and the limits. Install it as a Claude skill and the
model can produce the data and pull call stacks itself:

```bash
mkdir -p .claude/skills/callgraph
cp /path/to/callgraph-maven-plugin/skill/SKILL.md .claude/skills/callgraph/SKILL.md
```

Edit the default package for `callgraph.only` and `callgraph.includes` in the skill to match your
project. You can also paste the body into `CLAUDE.md` or another prompt.

Good questions for the model: "How is `X` reached?", "What does `X` call?", "Which test exercises
`X` and what did it call?", "Where does this exception start?", "Which Calcite version ran?".

## Development

The usual Maven way: `mvn test` runs the unit tests, `mvn verify` runs them and the integration
tests, `-DskipITs` skips the integration tests (`make verify`, `make install`, `make help`).

```bash
mvn verify                  # unit tests + integration tests (needs Docker)
mvn install -DskipITs       # install quickly, without the integration tests
mvn verify -Dit.test=DynamicRecordingIT -Dtest=NoUnitTests -Dsurefire.failIfNoSpecifiedTests=false
```

- **Unit tests** (`*Test`, Surefire) cover the report generation, the static analysis (it compiles
  small sample classes), the recorder (aggregation, exceptions, library lookup) and the plugin
  helpers.
- **Integration tests** (`*IT`, Failsafe, JUnit 5 and **Testcontainers**, in `it/src/test/java/callgraph/it`)
  run the plugin the way a user does. They are self-contained: they need the sources of this
  project and Docker, nothing else, and they behave the same from `mvn verify`, from the IDE and
  from any working folder.
  - `PluginContainer` starts one container (Maven 3.9 on Java 21, plus JDK 11 and 17, built from
    `it/src/test/resources/docker/Dockerfile`). Its Maven repository is a Docker volume (`callgraph-it-m2`),
    not your `~/.m2`: it caches downloads between runs and nothing is installed into the host. Only
    your `~/.m2/settings.xml` (proxy, mirrors) is mounted read-only.
  - Before the first scenario the container builds the collector and the plugin **from the current
    sources** and installs them into the volume, so the tests never run a stale plugin.
  - `AbstractPluginIT` copies a sample project from `it/src/test/resources/projects`, runs Maven in the
    container and returns the exit code and output.
  - Each scenario has an outcome decided by the design: the sample classes are compiled for Java
    11, which the bundled weaver reads, and the JVM of the tests varies.
  - `LogCaptureIT`: a sample that logs through SLF4J, on Logback and on slf4j-simple: the `.log`
    file of the test class with INFO, WARN and ERROR events (each once, with the method and the
    stack trace), the event of another thread, the link in the report, the levels, `OFF` and an
    unknown level.
  - `DynamicRecordingIT`: classes compiled for Java 11, 17 and 21 and tests on that JVM (the JVM
    really was that version, no weaver error, no class version warning, report, library list,
    recorded `ArithmeticException`); only the given tests run; failing tests are reported and do
    not fail the build, `failOnTestFailure` does but still writes the report; `phase=verify` runs
    Failsafe integration tests and `test` does not; dry run; `weaverJar`; the weaver and libraries
    come from the plugin's own dependencies; `callgraph.includes`; `query` (stacks and tree) on the
    recorded calls.
  - `StaticAnalysisIT`: calls, call stacks, thread information; modes (`short`, `full`, unknown
    rejected); stack count; dry run; `exclude`; `outputDirectory`; `pullDependencies`; library
    versions (a real dependency, with and without the pulled classpath); `query` with `stacks`,
    `callees`, `callers`, `list`, `path` and a rejected command.
  - `ReactorIT`: a multi-module build in Dremio's layout (`${revision}` from
    `.mvn/maven.config`, modules depending on each other): `-pl` selects one module, the
    aggregator is skipped, and `static` reports the modules and the calls between them.
  - `MavenOnOlderJavaIT`: Maven on Java 17 cannot load the plugin and says why.
- The first run builds the test image, pulls `eclipse-temurin:11-jdk`, `eclipse-temurin:17-jdk`,
  `maven:3.9.9-eclipse-temurin-21` and the Testcontainers helper image, and downloads the Maven
  dependencies into the volume, so Docker must be running and able to reach the registries (and
  Maven Central, or your proxy through `settings.xml`). Later runs reuse all of it.
  `make it-cache-clean` removes the volume. Extra arguments for the Maven in the container go into
  `-Dit.mavenArgs=...` (for example `-o` once the volume is filled).

Layout:

```
pom.xml                                      parent: versions, pinned plugins, the modules
collector/                                   callgraph-collector, Java 11: runs in the measured JVM
  src/main/java/callgraph/dynamic            recorder (Kieker writer, probes), recording format
  src/test/java                              unit tests of the recorder
core/                                        callgraph-core, Java 21: no Maven API
  src/main/java/callgraph                    static analysis, reports, queries
  src/test/java                              unit tests
plugin/                                      callgraph-maven-plugin: the three goals
  src/main/java/callgraph/maven              StaticMojo, DynamicMojo, QueryMojo and helpers
  src/test/java                              unit tests
cli/                                         callgraph-cli: runnable jar (shaded) for fast queries
it/                                          callgraph-it: integration tests only (Testcontainers)
  src/test/java/callgraph/it                 the ITs and their helpers
  src/test/resources/projects                sample projects the ITs run Maven on
  src/test/resources/docker/Dockerfile       the test environment (Maven on Java 21, JDK 11 and 17)
skill/SKILL.md                               the text for an LLM
```

## Log events

`callgraph:dynamic` also records the log events of the tests and writes them, in full and in order,
to a file next to the report of each test class: `report/<package>/<TestClass>.log` beside
`<TestClass>.md`. Nothing is aggregated.

```
14:03:11.482 INFO  [main] sample.Orders (sample.Orders#total) - processing 2 amounts
14:03:11.483 WARN  [main] sample.Orders (sample.Orders#total) - negative amount -2
14:03:11.490 INFO  [orders-worker] sample.Orders (sample.Orders#lambda$totalAsync$0) - async work on 3 amounts
14:03:11.495 ERROR [main] sample.Orders (sample.Orders#save) - cannot save
java.lang.IllegalStateException: db down
	at sample.Orders.save(Orders.java:27)
```

Time, level, thread, logger, then in brackets the innermost application method on the stack that
logged, the message, and the stack trace on the lines that follow. Search it with grep.

- Which events belong to a class: the time span in which the class ran, from the start of its first
  entry call (a test method, a `@BeforeAll`) to the end of its last. Every event in that span goes
  into the class's file, from any thread: work of planner and executor threads that the test waited
  for is there too. If two classes run at the same time (parallel tests), an event in both spans is
  written to both. Events outside every class go to `report/UNATTACHED.log`.
- `INDEX.md` has a "Log events" column in its table: one row per test class with the link to its
  `.log` and the number of events (and a link to `UNATTACHED.log`). The class report has a "Log
  events" section that links the same file.
- Two probes feed it. One watches the SLF4J call sites in the measured packages and works with any
  SLF4J backend. The other watches Logback's appender call and adds the formatted message and the
  exception for every logger (also libraries); when Logback is there the first one adds nothing, so
  an event is recorded once.
- It records what the logging framework would emit: a level that is off for a logger (for example
  DEBUG with the default configuration of slf4j-simple) does not produce events. Dremio's test
  configuration (`logback-test.xml`) sends `com.dremio` DEBUG to an appender that is not defined, so
  nothing is printed there; the recorder should still see those events, since Logback calls its
  appenders for every enabled event (not yet checked on Dremio).
- The recording is the raw file `raw/logs-*.tsv` (see `LogEntries` for the format); the reports are
  made from it together with `raw/windows-*.tsv`, the time span of each class.
- At most one million events are recorded; a note in the output says when the limit was reached.
  Messages are cut at 10 000 characters. The stack traces are kept in full.
- `-Dcallgraph.logs.level=OFF` weaves neither log probe and writes no log files.

## Known limitations

- Dynamic analysis needs the weaver to read the project's class files. The shipped AspectJ 1.9.22.1
  reads up to Java 22; for newer classes the goal prints a warning with the class file version, and
  `-Dcallgraph.weaverJar` takes a newer weaver. The table of what each AspectJ version reads is in
  `Preflight`.
- `THREADS.md` self time is wall time, so blocking waits and idle loops rank high; only methods
  called at least 5 times are listed.
- A dynamic class report holds the test thread; work on other threads is in `THREADS.md` and the
  dynamic queries, and cannot be tied to one test.
- Class reports are cut at `callgraph.maxLines`; `query` shows the rest.
- Native code and JDK classes are not recorded; a native call is only time inside the Java method
  that made it.
- The static graph does not see reflection, injection, RPC or callbacks from libraries. It keeps
  library calls only for a configured list of libraries and for thread hand-over APIs.
- `callgraph:static` can need a lot of heap on a large code base.

## Troubleshooting

- No recordings after `callgraph:dynamic` ("nothing recorded"): check `callgraph.includes` and the
  warning about class file versions in the output.
- `Unsupported class file major version` or weaver errors in the test output: see
  [Known limitations](#known-limitations).
- Maven cannot find artifacts offline: add `-o` or your proxy flags; a stale
  `_remote.repositories` marker in `~/.m2` can block offline resolution.
