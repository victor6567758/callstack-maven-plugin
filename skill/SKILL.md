---
name: callgraph
description: Find who calls a method, what it calls, how execution reaches it, and where an exception starts in a Java Maven project, from a static bytecode call graph and from recorded test runs (call trees with counts, times, exceptions, library versions). Use for questions about call chains, runtime paths, threads, and "where does this come from".
---

# Call chains for a Java Maven project

Two sources of call-chain context, three Maven goals. Use them before reading code: they tell you
where to look. Cite frames as `Class#method (File.java:line)`. Run commands from the root of the
project (the folder where Maven is started).

The tool is the Maven plugin `local.callgraph:callgraph-maven-plugin`:

| Goal | Use |
|---|---|
| `callgraph:static` | build the static call graph of the whole project |
| `callgraph:dynamic` | run the tests you name and record the calls they make |
| `callgraph:query` | pull call stacks (and callees, callers, paths, trees) of a method |

`callgraph:` is the short prefix; without it use
`local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:<goal>`. Add `-Dcallgraph.dryRun=true` to
`static` or `dynamic` to see what they would do without doing it.

## 1. Make the data (once per question area)

If `target/callgraph/` (or `<module>/target/callgraph/`) does not exist yet, produce it. Tell the
user which command you are about to run: builds and tests can take minutes.

    MAVEN_OPTS=-Xmx16g mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:static
    mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:dynamic -pl MODULE -Dtest=SomeTest -Dcallgraph.includes='com.acme..*'

- `static` needs compiled classes (`target/classes`) and a lot of memory on a big project.
  `-Dcallgraph.mode=full` is the slower, more detailed class hierarchy graph (default `short`).
  `-Dcallgraph.pullDependencies=true` resolves the dependencies of every module so library calls
  and versions are known. `-Dcallgraph.stack.count`, `.depth`, `.steps` set the stacks in the class
  reports (-1 = no bound).
- `dynamic` runs the tests selected by `-Dtest` in the module (`-pl`), with the recorder attached,
  and writes the reports. It measures only the packages in `callgraph.includes`; the default is
  `com.dremio`, Calcite and Arrow, so set it for other projects. `-Dcallgraph.phase=verify` also
  runs integration tests. It warns when the class files are newer than the shipped weaver reads (AspectJ 1.9.22.1, up to Java 22);
  then pass a newer `-Dcallgraph.weaverJar=<aspectjweaver.jar>`.
- If `dynamic` says "nothing recorded" although the tests ran, the pom's surefire argLine probably
  ignores `-DargLine`. Find the property it is built from and pass it with
  `-Dcallgraph.argLineProperty=<property>`.
- Dremio (run from the repository root with `./mvnw`; the recorder needs the module's siblings
  installed in `~/.m2`):

      ./mvnw local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:dynamic -pl oss/sabot/kernel -Dtest=TestName -Dcallgraph.argLineProperty=surefire.extra-args
      MAVEN_OPTS=-Xmx24g ./mvnw -N local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:static

## 2. Pull call stacks: `callgraph:query`

    mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:query -Dcallgraph.method='QueryContext#getCatalog'
    mvn local.callgraph:callgraph-maven-plugin:0.1.0-SNAPSHOT:query -Dcallgraph.source=dynamic -Dcallgraph.method='QueryContext#getCatalog' -Dcallgraph.only=com.acme

`callgraph.method` is a regex fragment of a method id (`Class#method`). Parameters:

- `callgraph.source`: `static` (default) or `dynamic`.
- `callgraph.command`: `stacks` (default: call stacks that reach the method). Static also has
  `callees`, `callers`, `list` (the matching ids with module and file:line) and `path` (shortest
  chain to `callgraph.to`). Dynamic also has `tree`.
- `callgraph.depth`, `callgraph.max`: most frames or levels, most stacks (-1 = no bound).
- `callgraph.only` (dynamic): id prefixes to keep, for example `com.acme`.
- `callgraph.thrownOnly=true` (dynamic `tree`): only the branches that lead to a frame that threw,
  with their parents. Use it on a generic frame to find where the exception starts.
- `callgraph.index` (static), `callgraph.module` (dynamic): which data to read; the defaults are
  `target/callgraph/static/raw/index.tsv` and the folder Maven started in.

`query` runs once per Maven invocation, also in a multi-module project started at the root; for
dynamic data give `callgraph.module` as a path from the root. Write long output to a file and read
it in parts.

"no recorded call matches X" means X was never called in that recording, not that the query is
wrong. When the test failed, the failure usually ends the run early: find the frames that carry
`!! threw` (query a method that did run, for example the last frame before the failure) and say
which stage did not run. When the exception sits in a generated or generic frame (for example
`Pipeline#executeStage`, which runs many stages), query that frame with `tree`
(`Pipeline#executeStage$`, `callgraph.only`, `callgraph.thrownOnly=true`) and read the deepest
`!! threw` line: that is where it starts.

The pattern is a regex that matches anywhere in the id. Dynamic ids end with the method name, so
anchor with `$` (`Class#method$`). Static ids end with the parameter list
(`Service#total(int[])`), so anchor with `\(` (`Service#total\(`), never `$`. Set `callgraph.only`
(for example `com.acme,org.apache.calcite`) and `callgraph.max` (3 is enough to start) to keep the
output short. `stacks` prints every frame of a path; `callgraph.depth` limits only `tree`.

If the static query says "no method matches" for a class that exists, the index does not hold it:
it has only the methods of classes under `callgraph.prefix` (and not matching `callgraph.exclude`),
plus calls into the libraries of `callgraph.libraries`; the methods inside a library are never in
it (a library class appears only as the target of a call from the project). Also check that the
module was compiled and that `callgraph:static` ran after the last code change. For a library
method that was executed, use the dynamic data.

Start with `-Dcallgraph.command=list` when the method name is not exact; if more than 8 methods
match, narrow the pattern. "How is X reached" -> `stacks`. "What does X do" -> `callees`. "Does A
reach B" -> `path`. Without Maven, `java -jar callgraph-cli.jar static stacks PATTERN` and
`java -jar callgraph-cli.jar dynamic tree PATTERN --module-dir MODULE` answer the same (faster).

## 3. How to read the static data

- Reports: `target/callgraph/static/report/` (`INDEX.md`, `MODULES.md`, `THREADS.md`,
  `<module>/<package>/<Class>.md`). In a class report, `Calls:` lists direct calls with
  `line N`; `implementations (N)` are the possible overriding targets (at most 5 shown);
  `Called by:` lists direct callers; `library code, not expanded` is a call into a library, tagged
  `{name}` with the library; the header lists the libraries with versions it calls.
- `Call stacks` in a class report: paths from an entry point down to the method, outermost first,
  `:N` = line of the call, `...` = more callers above or the search was cut. A stack that stops at a
  library callback (for example a framework calling a rule) continues in the dynamic data.
- Threads: the class header lists thread entry methods (`run()` or `call()` of Runnable, Callable,
  Thread) and where the class hands work to other threads (executors, `Thread#start`,
  `CompletableFuture`); `THREADS.md` collects them. The static graph cannot say which thread runs a
  method; that is in the dynamic reports.
- Not visible: reflection, injection, RPC and callbacks from libraries. "No callers found" can
  mean a public API entry point, not that nothing calls it.
- Output is capped; if it says truncated, lower `callgraph.depth` or narrow the pattern.

## 4. How to read the dynamic data

Only modules that `callgraph:dynamic` ran have `<module>/target/callgraph/dynamic/`. If it is
missing, say so or make it (section 1); do not guess.

Reading order: `INDEX.md` (test classes with their `.log` files, other entry classes, libraries with
versions), then
`THREADS.md` (hot methods on threads the tests did not start), then the test class report
(`<package>/<TestClass>.md`) or `callgraph:query` with `callgraph.source=dynamic` for one method
across all threads.

### How to read a call line

    com.x.Foo#bar  x4  [1.5 ms]  {calcite-core}  !! threw AssertionError: boom (1 of 4 calls)

- `Class#method`: the method; no parameter types (the static reports have them).
- `x4`: number of calls through this path. No `x` means one call.
- `[1.5 ms]`: wall time summed over those calls, including everything it called. It is not self
  time, it includes waiting, and instrumentation inflates it; compare only within one run.
- `{calcite-core}`: the method belongs to that library. No tag means project code. The full
  artifact and version (for example `org.apache.calcite:calcite-core:1.22.0-...`) is listed in
  "Libraries in these trees" (class reports), at the end of `dynamic` query output, and in
  `INDEX.md`. Read library source of exactly that version.
- Indentation: a line is called by the nearest line above it with one less level.
- `leaves: a x2, b`: calls with no callees, collapsed into one line (`dynamic tree`).
- `...`: the tree was cut at the depth limit. "Call trees stop after N lines per entry method"
  means the report was cut; use `callgraph:query` for the rest.
- `!! threw Type: message (N of M calls)`: that call ended with the exception in N of its M
  calls (`(all M calls)` if every call). The deepest frame carrying it is where it started;
  outer frames repeat it as it propagates. Merged paths also carry failures of sibling calls, so
  the count matters.

### Limits you must state when relevant

- Only Java methods in the measured packages are recorded. JDK classes and native code never
  appear; a native call is only time inside the Java method that called it.
- A class report shows only the test thread of that test class. Work on other threads (executors,
  RPC, framework threads) is a separate entry point: see `THREADS.md` and the dynamic query. The
  data cannot link such a thread to the test that triggered it.
- `THREADS.md` self time is wall time; its table lists methods called at least 5 times so idle
  background loops do not dominate.
- A report shows only what that test executed. A call that is absent may still happen.
- The recorder needs a weaver that reads the class files; `callgraph:dynamic` warns when it cannot.

### Logs of a test

`callgraph:dynamic` writes the log events of the tests (default level INFO,
`-Dcallgraph.logs.level=DEBUG|WARN|OFF`) in full and in order to `<TestClass>.log` next to the
`<TestClass>.md` of that test class (`target/callgraph/dynamic/report/<package>/`); `INDEX.md` lists
every test class with the link to its `.log` and the number of events. Read or grep it
instead of asking the tool: one line per event, `time LEVEL [thread] logger (Class#method that
logged) - message`, a stack trace on the lines after it. It holds the events of all threads during
the time the class ran, so planner and executor threads are in it. Events outside every test class
are in `report/UNATTACHED.log`. A log line names the method that logged it: use that with
`callgraph:query` (`stacks`, `tree`) to see how the code got there, and `!! threw` lines to see which
messages came before a failure. A level a logger has switched off is not recorded (for example DEBUG
when the backend only logs INFO); to get DEBUG rerun `callgraph:dynamic` with
`-Dcallgraph.logs.level=DEBUG`, it can be a lot, so grep.

### Performance questions

The recording can point at suspects, it is not a profiler. Use counts (`x N`) to find methods
called far too often and inclusive times to find slow paths inside one test. Times are wall times,
inflated by instrumentation of small methods, with waiting, locks and GC included: never quote them
as CPU cost, compare only within one run. For the hot method itself ask the user for a JFR or
async-profiler result, then use `callgraph:query` (`tree`, `stacks`) to show who calls it and how
often. The static data has no timing.

## Workflow

`query list` -> `query stacks` / `callees` (static) -> confirm with a dynamic run when a test exists
-> read source only at the `file:line` the tools give.
