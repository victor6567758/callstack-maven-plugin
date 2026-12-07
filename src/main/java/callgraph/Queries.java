package callgraph;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Command-line queries over the index: list, callees, callers, stacks, path. */
final class Queries {
  private Queries() {}

  static void run(String command, Args args) throws IOException {
    CallIndex index = CallIndex.read(Path.of(args.get("index", "target/callgraph/static/raw/index.tsv")));
    index.buildLookups();
    switch (command) {
      case "list" -> list(index, args);
      case "callees" -> tree(index, args, true);
      case "callers" -> tree(index, args, false);
      case "stacks" -> stacks(index, args);
      case "path" -> path(index, args);
      default -> throw new IllegalArgumentException("unknown command " + command);
    }
  }

  private static List<String> match(CallIndex index, String regex) {
    Pattern pattern = Pattern.compile(regex);
    Set<String> ids = new TreeSet<>();
    for (String id : index.info.keySet()) {
      if (pattern.matcher(id).find()) {
        ids.add(id);
      }
    }
    for (String id : index.byCallee.keySet()) {
      if (pattern.matcher(id).find()) {
        ids.add(id);
      }
    }
    return new ArrayList<>(ids);
  }

  private static String noMatch(String pattern) {
    return "no method matches " + pattern + "\n"
        + "The index holds the methods of the analyzed classes (callgraph.prefix, without"
        + " callgraph.exclude)\n"
        + "and the calls into the configured libraries (callgraph.libraries), not the methods"
        + " inside libraries.\n"
        + "Ids end with the parameter list, for example Service#total(int[]): end a pattern with"
        + " \\( not with $.\n"
        + "Run callgraph:static again after the code changed.";
  }

  private static void list(CallIndex index, Args args) {
    List<String> matches = match(index, args.positional(0));
    int limit = args.getInt("max-matches", 50);
    matches.stream().limit(limit).forEach(id -> System.out.println(describe(index, id)));
    if (matches.size() > limit) {
      System.out.println("... " + (matches.size() - limit) + " more, refine the pattern");
    }
    if (matches.isEmpty()) {
      System.out.println(noMatch(args.positional(0)));
    }
  }

  private static void tree(CallIndex index, Args args, boolean down) {
    List<String> matches = match(index, args.positional(0));
    if (matches.isEmpty()) {
      System.out.println(noMatch(args.positional(0)));
      return;
    }
    if (matches.size() > args.getInt("max-matches", 8)) {
      System.out.println(matches.size() + " methods match, refine the pattern:");
      matches.stream().limit(30).forEach(id -> System.out.println("  " + describe(index, id)));
      return;
    }
    int depth = args.getInt("depth", 3);
    int impls = args.getInt("impls", 5);
    int[] budget = {args.getInt("max-lines", 300)};
    for (String id : matches) {
      System.out.println(describe(index, id));
      Set<String> path = new HashSet<>();
      path.add(id);
      if (down) {
        walkDown(index, id, 1, depth, impls, path, budget);
      } else {
        walkUp(index, id, 1, depth, path, budget);
      }
      if (budget[0] <= 0) {
        System.out.println("... truncated, raise --max-lines or lower --depth");
        return;
      }
    }
  }

  private static void walkDown(CallIndex index, String id, int level, int maxDepth, int maxImpls,
      Set<String> path, int[] budget) {
    if (level > maxDepth) {
      return;
    }
    for (CallIndex.Site site : index.byCaller.getOrDefault(id, List.of())) {
      if (budget[0]-- <= 0) {
        return;
      }
      System.out.println(indent(level) + "-> " + site.declared() + " [" + site.kind() + "]"
          + linesText(site) + implNote(site) + externalNote(index, site));
      List<String> targets = site.impls().isEmpty() ? List.of(site.declared()) : site.impls();
      int shown = 0;
      for (String target : targets) {
        if (shown++ >= maxImpls) {
          break;
        }
        if (!path.add(target)) {
          continue;
        }
        if (!target.equals(site.declared()) && budget[0]-- > 0) {
          System.out.println(indent(level) + "   => " + target);
        }
        walkDown(index, target, level + 1, maxDepth, maxImpls, path, budget);
        path.remove(target);
      }
    }
  }

  private static void walkUp(CallIndex index, String id, int level, int maxDepth, Set<String> path,
      int[] budget) {
    if (level > maxDepth) {
      return;
    }
    Set<String> callers = new LinkedHashSet<>();
    Map<String, CallIndex.Site> siteByCaller = new HashMap<>();
    for (CallIndex.Site site : index.byCallee.getOrDefault(id, List.of())) {
      callers.add(site.caller());
      siteByCaller.putIfAbsent(site.caller(), site);
    }
    for (String caller : callers) {
      if (budget[0]-- <= 0) {
        return;
      }
      CallIndex.Site site = siteByCaller.get(caller);
      String via = site.declared().equals(id) ? "" : " via " + site.declared();
      System.out.println(indent(level) + "<- " + describe(index, caller) + via + linesText(site));
      if (path.add(caller)) {
        walkUp(index, caller, level + 1, maxDepth, path, budget);
        path.remove(caller);
      }
    }
  }

  private static void stacks(CallIndex index, Args args) {
    List<String> matches = match(index, args.positional(0));
    if (matches.isEmpty()) {
      System.out.println(noMatch(args.positional(0)));
      return;
    }
    if (matches.size() > args.getInt("max-matches", 8)) {
      System.out.println(matches.size() + " methods match, refine the pattern:");
      matches.stream().limit(30).forEach(id -> System.out.println("  " + describe(index, id)));
      return;
    }
    int depth = args.getInt("depth", 10);
    int max = args.getInt("max", 10);
    for (String id : matches) {
      System.out.println("Call stacks reaching " + describe(index, id));
      List<CallStacks.Stack> stacks = CallStacks.find(index, id, depth, max);
      if (stacks.isEmpty() || stacks.get(0).frames().size() == 1 && !stacks.get(0).open()) {
        System.out.println("  no callers found (entry point, or called only via reflection,"
            + " injection or RPC)");
        continue;
      }
      for (int i = 0; i < stacks.size(); i++) {
        printStack(index, i + 1, stacks.get(i));
      }
    }
  }

  private static void printStack(CallIndex index, int number, CallStacks.Stack stack) {
    List<CallStacks.Frame> frames = stack.frames();
    System.out.println("stack " + number + " (" + frames.size() + " frames, outermost first"
        + (stack.open() ? ", more callers above or recursion" : ", starts at an entry point") + "):");
    for (int i = 0; i < frames.size(); i++) {
      CallStacks.Frame frame = frames.get(i);
      String calls = frame.lines().isEmpty() ? "" : " calls next at line " + frame.lines();
      String via = frame.via() == null ? "" : " via " + frame.via();
      System.out.println("  " + (i + 1) + ". " + describe(index, frame.method()) + via + calls);
    }
  }

  private static void path(CallIndex index, Args args) {
    List<String> from = match(index, args.positional(0));
    List<String> to = match(index, args.positional(1));
    if (from.isEmpty() || to.isEmpty()) {
      System.out.println("no match for " + (from.isEmpty() ? "from" : "to") + " pattern");
      return;
    }
    int maxDepth = args.getInt("depth", 12);
    int wanted = args.getInt("max", 3);
    Set<String> targets = new HashSet<>(to);
    Map<String, String> parent = new HashMap<>();
    Map<String, Integer> distance = new HashMap<>();
    Deque<String> queue = new ArrayDeque<>();
    for (String start : from) {
      parent.put(start, null);
      distance.put(start, 0);
      queue.add(start);
    }
    int found = 0;
    while (!queue.isEmpty() && found < wanted) {
      String current = queue.poll();
      if (targets.contains(current) && !from.contains(current)) {
        printPath(index, parent, current);
        found++;
        continue;
      }
      int d = distance.get(current);
      if (d >= maxDepth) {
        continue;
      }
      for (CallIndex.Site site : index.byCaller.getOrDefault(current, List.of())) {
        List<String> next = site.impls().isEmpty() ? List.of(site.declared()) : site.impls();
        for (String candidate : next) {
          if (!parent.containsKey(candidate)) {
            parent.put(candidate, current);
            distance.put(candidate, d + 1);
            queue.add(candidate);
          }
        }
      }
    }
    if (found == 0) {
      System.out.println("no path within depth " + maxDepth
          + " (the static graph does not see reflection, injection or RPC hops)");
    }
  }

  private static void printPath(CallIndex index, Map<String, String> parent, String end) {
    List<String> steps = new ArrayList<>();
    for (String id = end; id != null; id = parent.get(id)) {
      steps.add(id);
    }
    Collections.reverse(steps);
    System.out.println("path (" + (steps.size() - 1) + " calls):");
    for (int i = 0; i < steps.size(); i++) {
      System.out.println("  " + (i + 1) + ". " + describe(index, steps.get(i)));
    }
  }

  private static String describe(CallIndex index, String id) {
    CallIndex.Info info = index.info.get(id);
    if (info == null) {
      return id;
    }
    String where = info.file() == null ? "" : " " + info.file() + (info.line() > 0 ? ":" + info.line() : "");
    return id + "  [" + info.module() + where + "]";
  }

  private static String linesText(CallIndex.Site site) {
    List<Integer> lines = site.lines().stream().filter(l -> l > 0).toList();
    return lines.isEmpty() ? "" : " line " + lines;
  }

  private static String implNote(CallIndex.Site site) {
    boolean onlyDeclared = site.impls().size() == 1 && site.impls().get(0).equals(site.declared());
    return site.implCount() > 1 || (!site.impls().isEmpty() && !onlyDeclared)
        ? " (" + site.implCount() + " implementations)" : "";
  }

  private static String externalNote(CallIndex index, CallIndex.Site site) {
    return site.impls().isEmpty() && !index.info.containsKey(site.declared())
        ? " (library code, not expanded)" : "";
  }

  private static String indent(int level) {
    return "  ".repeat(level);
  }
}
