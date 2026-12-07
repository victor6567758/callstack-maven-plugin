package callgraph;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** In-memory call graph: one {@link Site} per (caller, declared target) with its implementations. */
final class CallIndex {
  /** A call as written in the caller, plus the concrete methods it can reach. */
  record Site(
      String caller, String kind, String declared, List<Integer> lines, List<String> impls,
      int implCount) {}

  record Info(String module, String file, int line) {}

  final Map<String, Info> info = new HashMap<>();
  final List<Site> sites = new ArrayList<>();
  final Map<String, List<Site>> byCaller = new HashMap<>();
  final Map<String, List<Site>> byCallee = new HashMap<>();
  /** Library class to Maven artifact (group:artifact:version), for classes the project calls. */
  final Map<String, String> libraryByClass = new HashMap<>();
  /** Method id to "runnable", "callable" or "thread" for run() and call() methods of project classes. */
  final Map<String, String> threadEntries = new HashMap<>();

  void buildLookups() {
    byCaller.clear();
    byCallee.clear();
    for (Site site : sites) {
      byCaller.computeIfAbsent(site.caller(), k -> new ArrayList<>()).add(site);
      Set<String> targets = new LinkedHashSet<>();
      targets.add(site.declared());
      targets.addAll(site.impls());
      for (String target : targets) {
        byCallee.computeIfAbsent(target, k -> new ArrayList<>()).add(site);
      }
    }
  }

  void write(Path file) throws IOException {
    try (BufferedWriter writer = Files.newBufferedWriter(file)) {
      for (Map.Entry<String, Info> entry : info.entrySet()) {
        Info value = entry.getValue();
        writer.write(String.join("\t", "M", entry.getKey(), value.module(),
            value.file() == null ? "-" : value.file(), Integer.toString(value.line())));
        writer.newLine();
      }
      for (Site site : sites) {
        writer.write(String.join("\t", "C", site.caller(), site.kind(), site.declared(),
            site.lines().stream().map(String::valueOf).collect(Collectors.joining(",")),
            Integer.toString(site.implCount()), String.join("|", site.impls())));
        writer.newLine();
      }
      for (Map.Entry<String, String> entry : libraryByClass.entrySet()) {
        writer.write(String.join("\t", "L", entry.getKey(), entry.getValue()));
        writer.newLine();
      }
      for (Map.Entry<String, String> entry : threadEntries.entrySet()) {
        writer.write(String.join("\t", "T", entry.getKey(), entry.getValue()));
        writer.newLine();
      }
    }
  }

  static CallIndex read(Path file) throws IOException {
    CallIndex index = new CallIndex();
    try (BufferedReader reader = Files.newBufferedReader(file)) {
      String line;
      while ((line = reader.readLine()) != null) {
        String[] parts = line.split("\t", -1);
        if (parts[0].equals("M")) {
          index.info.put(parts[1], new Info(parts[2], parts[3].equals("-") ? null : parts[3],
              Integer.parseInt(parts[4])));
        } else if (parts[0].equals("C")) {
          List<Integer> lines = parts[4].isEmpty() ? List.of()
              : Arrays.stream(parts[4].split(",")).map(Integer::valueOf).toList();
          List<String> impls = parts[6].isEmpty() ? List.of() : List.of(parts[6].split("\\|"));
          index.sites.add(new Site(parts[1], parts[2], parts[3], lines,
              impls, Integer.parseInt(parts[5])));
        } else if (parts[0].equals("L")) {
          index.libraryByClass.put(parts[1], parts[2]);
        } else if (parts[0].equals("T")) {
          index.threadEntries.put(parts[1], parts[2]);
        }
      }
    }
    return index;
  }
}
