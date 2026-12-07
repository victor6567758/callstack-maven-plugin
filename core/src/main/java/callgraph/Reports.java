package callgraph;

import callgraph.model.CallEntry;
import callgraph.model.CallStackEntry;
import callgraph.model.CallerEntry;
import callgraph.model.ClassReport;
import callgraph.model.Kind;
import callgraph.model.MethodDetail;
import callgraph.model.MethodSummary;
import callgraph.model.StackFrame;
import callgraph.report.MarkdownRenderer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes the static report: one Markdown file per class, a module table and an index. */
final class Reports {
  private static final Logger LOG = LoggerFactory.getLogger(Reports.class);

  private static final int MAX_CALLS = 60;
  private static final int MAX_CALLERS = 20;
  private static final int MAX_IMPLEMENTATIONS_SHOWN = 5;
  private static final int MAX_SUMMARY_ROWS = 40;
  private static final int TREE_DEPTH = 12;
  private static final int MAX_LIBRARIES_IN_HEADER = 8;
  private static final int PROGRESS_STEP = 10_000;
  private static final int THREAD_ROWS = 400;
  private static final int LIBRARY_ROWS = 80;

  private Reports() {}

  /**
   * How many call stacks each method gets in its class report. A negative number means no bound.
   *
   * @param count stacks per method; 0 switches stacks off
   * @param depth most frames per stack
   * @param steps search steps per method before the shortest unfinished paths are used
   */
  record StackOptions(int count, int depth, int steps) {
    static final StackOptions NONE = new StackOptions(0, 0, 0);
    private static final int DEFAULT_COUNT = 10;
    private static final int DEFAULT_DEPTH = 10;
    private static final int DEFAULT_STEPS = 20_000;

    static StackOptions from(Args args) {
      return new StackOptions(args.getInt("stack-count", DEFAULT_COUNT),
          args.getInt("stack-depth", DEFAULT_DEPTH), args.getInt("stack-steps", DEFAULT_STEPS));
    }

    boolean enabled() {
      return count != 0;
    }
  }

  static void write(CallIndex index, Path out) throws IOException {
    write(index, out, StackOptions.NONE);
  }

  static void write(CallIndex index, Path out, StackOptions stackOptions) throws IOException {
    removeOldReports(out);
    MarkdownRenderer renderer = new MarkdownRenderer(TREE_DEPTH);
    Map<String, List<String>> methodsByClass = new TreeMap<>();
    for (String id : index.info.keySet()) {
      if (index.byCaller.containsKey(id) || index.byCallee.containsKey(id)) {
        methodsByClass.computeIfAbsent(Names.classOf(id), k -> new ArrayList<>()).add(id);
      }
    }

    Map<String, int[]> moduleStats = new TreeMap<>();
    int processed = 0;
    for (Map.Entry<String, List<String>> entry : methodsByClass.entrySet()) {
      List<String> methods = entry.getValue();
      methods.sort(Comparator.comparingInt((String id) -> index.info.get(id).line())
          .thenComparing(Comparator.naturalOrder()));
      String module = index.info.get(methods.get(0)).module();
      Path file = out.resolve(modulePath(module)).resolve(entry.getKey().replace('.', '/') + ".md");
      Files.createDirectories(file.getParent());
      Files.writeString(file, renderer.render(
          classReport(index, entry.getKey(), module, methods, stackOptions)));
      int[] stats = moduleStats.computeIfAbsent(module, k -> new int[2]);
      stats[0]++;
      stats[1] += methods.size();
      if (stackOptions.enabled() && (processed + methods.size()) / PROGRESS_STEP > processed / PROGRESS_STEP) {
        LOG.info("callgraph: reports written for {} methods", processed + methods.size());
      }
      processed += methods.size();
    }
    Files.writeString(out.resolve("MODULES.md"), moduleTable(index));
    Files.writeString(out.resolve("THREADS.md"), threadsPage(index));
    Files.writeString(out.resolve("INDEX.md"), indexPage(index, moduleStats));
  }

  /** Deletes report directories and .md files from earlier runs in a directory named "report". */
  private static void removeOldReports(Path out) throws IOException {
    if (!out.getFileName().toString().equals("report") || !Files.isDirectory(out)) {
      return;
    }
    try (var children = Files.list(out)) {
      for (Path child : children.toList()) {
        if (Files.isDirectory(child)) {
          try (var tree = Files.walk(child)) {
            for (Path path : tree.sorted(Comparator.reverseOrder()).toList()) {
              Files.delete(path);
            }
          }
        } else if (child.getFileName().toString().endsWith(".md")) {
          Files.delete(child);
        }
      }
    }
  }

  private static ClassReport classReport(CallIndex index, String className, String module,
      List<String> methods, StackOptions stackOptions) {
    CallIndex.Info first = index.info.get(methods.get(0));
    List<MethodSummary> summary = methods.stream()
        .sorted(Comparator.comparingInt((String id) -> callerCount(index, id)).reversed()
            .thenComparing(Comparator.naturalOrder()))
        .limit(MAX_SUMMARY_ROWS)
        .map(id -> new MethodSummary(Names.signatureOf(id), -1, callerCount(index, id),
            index.byCaller.getOrDefault(id, List.of()).size()))
        .toList();
    List<MethodDetail> details = methods.stream()
        .map(id -> methodDetail(index, id, stackOptions)).toList();
    return new ClassReport(Kind.STATIC, className, module, first.file(),
        classFacts(index, methods), summary, List.of(), details, List.of());
  }

  /** Header lines: size, the libraries (with versions) the class calls, and thread information. */
  private static List<String> classFacts(CallIndex index, List<String> methods) {
    Map<String, Integer> librarySites = new TreeMap<>();
    List<String> entries = new ArrayList<>();
    List<String> starts = new ArrayList<>();
    for (String id : methods) {
      String entryKind = index.threadEntries.get(id);
      if (entryKind != null) {
        entries.add("`" + Names.signatureOf(id) + "` (" + entryKind + ")");
      }
      for (CallIndex.Site site : index.byCaller.getOrDefault(id, List.of())) {
        String declaredClass = Names.classOf(site.declared());
        String artifact = index.libraryByClass.get(declaredClass);
        if (artifact != null) {
          librarySites.merge(artifact, 1, Integer::sum);
        }
        if (ThreadApis.startsThread(declaredClass, methodName(site.declared()))) {
          starts.add("`" + Names.signatureOf(id) + "` line " + lineText(site) + " via `"
              + simpleClass(declaredClass) + "#" + methodName(site.declared()) + "`");
        }
      }
    }
    List<String> facts = new ArrayList<>();
    facts.add("Methods with calls or callers: " + methods.size());
    if (!librarySites.isEmpty()) {
      facts.add("Libraries called (artifact, call sites): " + librarySites.entrySet().stream()
          .limit(MAX_LIBRARIES_IN_HEADER)
          .map(e -> "`" + e.getKey() + "` (" + e.getValue() + ")")
          .collect(Collectors.joining(", "))
          + (librarySites.size() > MAX_LIBRARIES_IN_HEADER ? ", ..." : ""));
    }
    if (!entries.isEmpty()) {
      facts.add("Thread entry methods (run or call of Runnable, Callable, Thread): "
          + String.join(", ", entries));
    }
    if (!starts.isEmpty()) {
      facts.add("Hands work to other threads in: " + String.join(", ", starts));
    }
    return facts;
  }

  private static String methodName(String methodId) {
    String signature = Names.signatureOf(methodId);
    return signature.substring(0, signature.indexOf('('));
  }

  private static String simpleClass(String className) {
    return className.substring(className.lastIndexOf('.') + 1);
  }

  private static String lineText(CallIndex.Site site) {
    List<Integer> lines = site.lines().stream().filter(line -> line > 0).toList();
    return lines.isEmpty() ? "?" : lines.stream().map(String::valueOf).collect(Collectors.joining(","));
  }

  private static MethodDetail methodDetail(CallIndex index, String id, StackOptions stackOptions) {
    CallIndex.Info info = index.info.get(id);
    List<CallIndex.Site> calls = index.byCaller.getOrDefault(id, List.of());
    List<CallEntry> callEntries = calls.stream().limit(MAX_CALLS)
        .map(site -> callEntry(index, site)).toList();

    Map<String, CallIndex.Site> callers = new LinkedHashMap<>();
    for (CallIndex.Site site : index.byCallee.getOrDefault(id, List.of())) {
      callers.putIfAbsent(site.caller(), site);
    }
    List<CallerEntry> callerEntries = callers.values().stream().limit(MAX_CALLERS)
        .map(site -> callerEntry(index, site, id)).toList();

    return new MethodDetail(Names.signatureOf(id), info.file(), info.line(), callEntries,
        Math.max(0, calls.size() - MAX_CALLS), callerEntries,
        Math.max(0, callers.size() - MAX_CALLERS), stacks(index, id, stackOptions));
  }

  private static List<CallStackEntry> stacks(CallIndex index, String id, StackOptions options) {
    if (!options.enabled() || !index.byCallee.containsKey(id)) {
      return List.of();
    }
    return CallStacks.find(index, id, options.depth(), options.count(), options.steps()).stream()
        .filter(stack -> stack.frames().size() > 1)
        .map(stack -> new CallStackEntry(stack.frames().stream()
            .map(frame -> new StackFrame(frame.method(), frame.lines(), frame.via()))
            .toList(), stack.open()))
        .toList();
  }

  private static CallEntry callEntry(CallIndex index, CallIndex.Site site) {
    List<Integer> lines = site.lines().stream().filter(line -> line > 0).toList();
    boolean onlyDeclared = site.impls().size() == 1 && site.impls().get(0).equals(site.declared());
    List<String> implementations = site.impls().isEmpty() || onlyDeclared
        ? List.of()
        : site.impls().stream().limit(MAX_IMPLEMENTATIONS_SHOWN).toList();
    boolean libraryOnly = site.impls().isEmpty() && !index.info.containsKey(site.declared());
    return new CallEntry(site.declared(), site.kind(), lines, implementations, site.implCount(),
        libraryOnly, index.libraryByClass.get(Names.classOf(site.declared())));
  }

  private static CallerEntry callerEntry(CallIndex index, CallIndex.Site site, String id) {
    CallIndex.Info callerInfo = index.info.get(site.caller());
    return new CallerEntry(site.caller(),
        callerInfo == null ? null : callerInfo.module(),
        site.declared().equals(id) ? null : site.declared());
  }

  private static int callerCount(CallIndex index, String id) {
    return (int) index.byCallee.getOrDefault(id, List.of()).stream()
        .filter(site -> site.declared().equals(id))
        .map(CallIndex.Site::caller).distinct().count();
  }

  private static String moduleTable(CallIndex index) {
    Map<String, Integer> counts = new HashMap<>();
    for (CallIndex.Site site : index.sites) {
      CallIndex.Info callerInfo = index.info.get(site.caller());
      if (callerInfo == null) {
        continue;
      }
      List<String> targets = site.impls().isEmpty() ? List.of(site.declared()) : site.impls();
      for (String target : targets) {
        CallIndex.Info targetInfo = index.info.get(target);
        if (targetInfo != null && !targetInfo.module().equals(callerInfo.module())
            && !callerInfo.module().equals("-") && !targetInfo.module().equals("-")) {
          counts.merge(callerInfo.module() + " -> " + targetInfo.module(), 1, Integer::sum);
        }
      }
    }
    StringBuilder sb = new StringBuilder("# Module dependencies (call edges between modules)\n\n");
    sb.append("| Calls | From -> To |\n|---:|---|\n");
    counts.entrySet().stream()
        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
        .limit(150)
        .forEach(e -> sb.append("| ").append(e.getValue()).append(" | `").append(e.getKey()).append("` |\n"));
    return sb.toString();
  }

  private static String indexPage(CallIndex index, Map<String, int[]> moduleStats) {
    StringBuilder sb = new StringBuilder("# Static call graph\n\n");
    sb.append("Reports mirror `<module>/<package>/<Class>.md`. See also [MODULES.md](MODULES.md)"
        + " and [THREADS.md](THREADS.md).\n\n");
    sb.append("## Most called methods (distinct callers)\n\n| Callers | Method |\n|---:|---|\n");
    index.info.keySet().stream()
        .sorted(Comparator.comparingInt((String id) -> callerCount(index, id)).reversed()
            .thenComparing(Comparator.naturalOrder()))
        .limit(30)
        .forEach(id -> sb.append("| ").append(callerCount(index, id)).append(" | `")
            .append(id).append("` |\n"));
    sb.append("\n## Modules\n\n");
    sb.append("| Module | Classes | Methods |\n|---|---:|---:|\n");
    moduleStats.forEach((module, stats) -> sb.append("| `").append(module).append("` | ")
        .append(stats[0]).append(" | ").append(stats[1]).append(" |\n"));
    appendLibraries(sb, index);
    return sb.toString();
  }

  private static void appendLibraries(StringBuilder sb, CallIndex index) {
    Map<String, Integer> sitesByArtifact = new TreeMap<>();
    Map<String, Set<String>> classesByArtifact = new HashMap<>();
    for (CallIndex.Site site : index.sites) {
      String className = Names.classOf(site.declared());
      String artifact = index.libraryByClass.get(className);
      if (artifact != null) {
        sitesByArtifact.merge(artifact, 1, Integer::sum);
        classesByArtifact.computeIfAbsent(artifact, k -> new HashSet<>()).add(className);
      }
    }
    if (sitesByArtifact.isEmpty()) {
      return;
    }
    sb.append("\n## Libraries called from the project\n\n"
        + "| Artifact (group:artifact:version) | Call sites | Classes |\n|---|---:|---:|\n");
    sitesByArtifact.entrySet().stream()
        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
            .thenComparing(Map.Entry.comparingByKey()))
        .limit(LIBRARY_ROWS)
        .forEach(e -> sb.append("| `").append(e.getKey()).append("` | ").append(e.getValue())
            .append(" | ").append(classesByArtifact.get(e.getKey()).size()).append(" |\n"));
  }

  /** What the code says about threads; which thread runs a method is a run-time fact. */
  private static String threadsPage(CallIndex index) {
    StringBuilder sb = new StringBuilder("# Threads, static view\n\n");
    sb.append("What the code says about threads: `run()` or `call()` of Runnable, Callable and"
        + " Thread classes, and calls that hand work to another thread (executors,"
        + " `Thread#start`, `CompletableFuture`). The graph cannot know which thread runs a"
        + " method; the dynamic reports (`THREADS.md` next to them) show that. A task submitted as a"
        + " lambda appears only as the call below, not as an entry method.\n\n");

    List<String> entries = index.threadEntries.keySet().stream().sorted().toList();
    sb.append("## Thread entry methods\n\n| Module | Kind | Method |\n|---|---|---|\n");
    entries.stream().limit(THREAD_ROWS).forEach(id -> sb.append("| `").append(moduleOf(index, id))
        .append("` | ").append(index.threadEntries.get(id)).append(" | `").append(id)
        .append("` |\n"));
    if (entries.size() > THREAD_ROWS) {
      sb.append("\n... ").append(entries.size() - THREAD_ROWS).append(" more\n");
    }

    List<String[]> starts = new ArrayList<>();
    for (CallIndex.Site site : index.sites) {
      String declaredClass = Names.classOf(site.declared());
      String name = methodName(site.declared());
      if (ThreadApis.startsThread(declaredClass, name)) {
        starts.add(new String[] {moduleOf(index, site.caller()), site.caller(),
            simpleClass(declaredClass) + "#" + name, lineText(site)});
      }
    }
    starts.sort(Comparator.<String[], String>comparing(row -> row[0]).thenComparing(row -> row[1]));
    sb.append("\n## Calls that hand work to other threads\n\n"
        + "| Module | Caller | API | Line |\n|---|---|---|---|\n");
    starts.stream().limit(THREAD_ROWS).forEach(row -> sb.append("| `").append(row[0])
        .append("` | `").append(row[1]).append("` | `").append(row[2]).append("` | ")
        .append(row[3]).append(" |\n"));
    if (starts.size() > THREAD_ROWS) {
      sb.append("\n... ").append(starts.size() - THREAD_ROWS).append(" more\n");
    }
    return sb.toString();
  }

  private static String moduleOf(CallIndex index, String id) {
    CallIndex.Info info = index.info.get(id);
    return info == null ? "-" : info.module();
  }

  private static String modulePath(String module) {
    return module.equals("-") ? "_unknown" : module;
  }
}
