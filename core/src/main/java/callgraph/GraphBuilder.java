package callgraph;

import com.ibm.wala.classLoader.CallSiteReference;
import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.core.util.config.AnalysisScopeReader;
import com.ibm.wala.ipa.callgraph.AnalysisScope;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.cha.CHACallGraph;
import com.ibm.wala.ipa.callgraph.impl.AllApplicationEntrypoints;
import com.ibm.wala.ipa.cha.ClassHierarchyFactory;
import com.ibm.wala.ipa.cha.IClassHierarchy;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.MethodReference;
import com.ibm.wala.classLoader.ShrikeBTMethod;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.function.Function;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the call index with WALA: a class-hierarchy call graph where every application method is a
 * root. Calls are kept as written (declared target) with the implementations they can reach.
 */
final class GraphBuilder {
  private static final Logger LOG = LoggerFactory.getLogger(GraphBuilder.class);

  private final ProjectScanner.Scan scan;
  private final Filter filter;
  private final int maxImpls;
  private final long start = System.nanoTime();
  private final boolean direct;
  private IClassHierarchy hierarchy;

  GraphBuilder(ProjectScanner.Scan scan, Filter filter, int maxImpls, boolean direct) {
    this.scan = scan;
    this.filter = filter;
    this.maxImpls = maxImpls;
    this.direct = direct;
  }

  CallIndex build() throws Exception {
    CallIndex index = buildCallIndex();
    addThreadEntries(index);
    addLibraryVersions(index);
    return index;
  }

  /** Marks run() of Runnable and Thread classes and call() of Callable classes of the project. */
  private void addThreadEntries(CallIndex index) {
    for (IClass clazz : hierarchy) {
      if (!clazz.getClassLoader().getReference().equals(ClassLoaderReference.Application)
          || clazz.isInterface() || clazz.isAbstract()
          || !filter.acceptsClass(Names.className(clazz.getName()))) {
        continue;
      }
      String kind = threadKind(clazz);
      if (kind == null) {
        continue;
      }
      String entryName = kind.equals("callable") ? "call" : "run";
      for (IMethod method : clazz.getDeclaredMethods()) {
        if (method.getName().toString().equals(entryName)
            && method.getDescriptor().getNumberOfParameters() == 0 && !method.isAbstract()) {
          register(index, method);
          index.threadEntries.put(Names.methodId(method), kind);
        }
      }
    }
    log("thread entry methods=" + index.threadEntries.size());
  }

  private static String threadKind(IClass clazz) {
    for (IClass type = clazz; type != null; type = type.getSuperclass()) {
      if (Names.className(type.getName()).equals("java.lang.Thread")) {
        return "thread";
      }
    }
    for (IClass implemented : clazz.getAllImplementedInterfaces()) {
      String name = Names.className(implemented.getName());
      if (name.equals("java.lang.Runnable")) {
        return "runnable";
      }
      if (name.equals("java.util.concurrent.Callable")) {
        return "callable";
      }
    }
    return null;
  }

  /** Finds the artifact (with version) of every library class that the project calls. */
  private void addLibraryVersions(CallIndex index) {
    Set<String> libraryClasses = new TreeSet<>();
    for (CallIndex.Site site : index.sites) {
      String className = Names.classOf(site.declared());
      if (!scan.moduleByClass().containsKey(className)) {
        libraryClasses.add(className);
      }
    }
    index.libraryByClass.putAll(LibraryJars.artifactsOf(libraryClasses, scan.lib()));
    log("library classes called=" + libraryClasses.size() + ", with a version="
        + index.libraryByClass.size());
  }

  private CallIndex buildCallIndex() throws Exception {
    AnalysisScope scope = AnalysisScopeReader.instance.makeJavaBinaryAnalysisScope(scan.app(), null);
    addLibraries(scope);
    hierarchy = ClassHierarchyFactory.make(scope);
    log("class hierarchy: classes=" + hierarchy.getNumberOfClasses());
    if (direct) {
      return buildDirect();
    }

    CHACallGraph callGraph = new CHACallGraph(hierarchy, true);
    long[] totals = countConcreteMethods();
    log("concrete methods: application=" + totals[0] + " library=" + totals[1]);
    Thread heartbeat = startHeartbeat(callGraph, totals[0], totals[0] + totals[1]);
    try {
      callGraph.init(new AllApplicationEntrypoints(scope, hierarchy));
    } finally {
      heartbeat.interrupt();
    }
    log("call graph: nodes=" + callGraph.getNumberOfNodes());

    CallIndex index = new CallIndex();
    long nodes = 0;
    for (CGNode caller : callGraph) {
      IMethod callerMethod = caller.getMethod();
      if (!accepts(callerMethod)) {
        continue;
      }
      register(index, callerMethod);
      collectSites(index, callerMethod, caller.iterateCallSites(),
          site -> graphTargets(callGraph, caller, site));
      if (++nodes % 20000 == 0) {
        log("processed methods=" + nodes + " sites=" + index.sites.size());
      }
    }
    log("index: methods=" + index.info.size() + " call sites=" + index.sites.size());
    return index;
  }

  private long[] countConcreteMethods() {
    long application = 0;
    long library = 0;
    for (IClass clazz : hierarchy) {
      boolean isApplication = clazz.getClassLoader().getReference().equals(ClassLoaderReference.Application);
      for (IMethod method : clazz.getDeclaredMethods()) {
        if (method.isAbstract() || method.isNative()) {
          continue;
        }
        if (isApplication) {
          application++;
        } else {
          library++;
        }
      }
    }
    return new long[] {application, library};
  }

  /** Prints node count, rate and a rough percent (upper bound: reachable library is a subset). */
  private Thread startHeartbeat(CHACallGraph callGraph, long applicationMethods, long maxNodes) {
    Thread thread = new Thread(() -> {
      long previous = 0;
      try {
        while (true) {
          Thread.sleep(30_000);
          long nodes = callGraph.getNumberOfNodes();
          long beyondEntryPoints = Math.max(0, nodes - applicationMethods);
          log(String.format("call graph growing: nodes=%d (+%d in 30s), reached library methods=%d,"
              + " at most %.0f%% of %d possible nodes",
              nodes, nodes - previous, beyondEntryPoints, 100.0 * nodes / maxNodes, maxNodes));
          previous = nodes;
        }
      } catch (InterruptedException e) {
        // call graph finished
      }
    }, "callgraph-heartbeat");
    thread.setDaemon(true);
    thread.start();
    return thread;
  }

  private void addLibraries(AnalysisScope scope) {
    int skipped = 0;
    for (String jar : scan.lib().split(File.pathSeparator)) {
      if (jar.isEmpty()) {
        continue;
      }
      try {
        AnalysisScopeReader.instance.addClassPathToScope(jar, scope, ClassLoaderReference.Extension);
      } catch (RuntimeException | Error e) {
        skipped++;
        LOG.warn("skipped library {}: {}", jar, e.getMessage());
      }
    }
    log("libraries skipped=" + skipped);
  }

  /** Application methods only: reads each method's call sites and asks the hierarchy for targets. */
  private CallIndex buildDirect() {
    CallIndex index = new CallIndex();
    long methods = 0;
    for (IClass clazz : hierarchy) {
      if (!clazz.getClassLoader().getReference().equals(ClassLoaderReference.Application)) {
        continue;
      }
      for (IMethod method : clazz.getDeclaredMethods()) {
        if (method.isAbstract() || method.isNative() || !accepts(method)
            || !(method instanceof ShrikeBTMethod bytecodeMethod)) {
          continue;
        }
        register(index, method);
        collectSites(index, method, callSitesOf(bytecodeMethod), this::directTargets);
        if (++methods % 5000 == 0) {
          log("processed methods=" + methods + " sites=" + index.sites.size());
        }
      }
    }
    log("index: methods=" + index.info.size() + " call sites=" + index.sites.size());
    return index;
  }

  private Iterator<CallSiteReference> callSitesOf(ShrikeBTMethod method) {
    try {
      return method.getCallSites().iterator();
    } catch (Exception e) {
      return Collections.emptyIterator();
    }
  }

  private Collection<IMethod> directTargets(CallSiteReference site) {
    try {
      MethodReference declared = site.getDeclaredTarget();
      if (site.isStatic() || site.isSpecial()) {
        IMethod resolved = hierarchy.resolveMethod(declared);
        return resolved == null ? List.of() : List.of(resolved);
      }
      Collection<IMethod> targets = hierarchy.getPossibleTargets(declared);
      return targets == null ? List.of() : targets;
    } catch (RuntimeException e) {
      return List.of();
    }
  }

  private static Collection<IMethod> graphTargets(CHACallGraph callGraph, CGNode caller,
      CallSiteReference site) {
    List<IMethod> targets = new ArrayList<>();
    for (CGNode target : callGraph.getPossibleTargets(caller, site)) {
      targets.add(target.getMethod());
    }
    return targets;
  }

  private void collectSites(CallIndex index, IMethod callerMethod,
      Iterator<CallSiteReference> callSites, Function<CallSiteReference, Collection<IMethod>> targetsOf) {
    String callerId = Names.methodId(callerMethod);
    Map<String, SiteBuilder> merged = new LinkedHashMap<>();
    while (callSites.hasNext()) {
      CallSiteReference site = callSites.next();
      MethodReference declared = site.getDeclaredTarget();
      String declaredClass = Names.className(declared.getDeclaringClass().getName());
      String declaredName = declared.getSelector().getName().toString();
      String declaredId = Names.methodId(declared.getDeclaringClass().getName(),
          declared.getSelector().getName(), declared.getSelector().getDescriptor());

      List<String> impls = new ArrayList<>();
      for (IMethod targetMethod : targetsOf.apply(site)) {
        if (accepts(targetMethod)) {
          register(index, targetMethod);
          impls.add(Names.methodId(targetMethod));
        }
      }
      boolean declaredInProject = filter.acceptsMethod(declaredClass, declaredName);
      if (!declaredInProject && impls.isEmpty() && !filter.acceptsExternal(declaredClass)
          && !ThreadApis.startsThread(declaredClass, declaredName)) {
        continue;
      }
      if (declaredInProject) {
        IMethod resolved = hierarchy.resolveMethod(declared);
        if (resolved != null) {
          register(index, resolved);
        }
      }
      String kind = kindOf(site);
      SiteBuilder builder = merged.computeIfAbsent(kind + "|" + declaredId,
          k -> new SiteBuilder(kind, declaredId));
      builder.lines.add(lineOf(callerMethod, site));
      builder.impls.addAll(impls);
    }
    for (SiteBuilder builder : merged.values()) {
      index.sites.add(builder.toSite(callerId, maxImpls));
    }
  }

  private boolean accepts(IMethod method) {
    return filter.acceptsMethod(
        Names.className(method.getDeclaringClass().getName()), method.getName().toString());
  }

  private void register(CallIndex index, IMethod method) {
    String id = Names.methodId(method);
    if (index.info.containsKey(id)) {
      return;
    }
    String className = Names.className(method.getDeclaringClass().getName());
    String module = scan.moduleByClass().getOrDefault(className, "-");
    String file = method.getDeclaringClass().getSourceFileName();
    if (file == null) {
      String simple = className.substring(className.lastIndexOf('.') + 1);
      file = simple.split("\\$")[0] + ".java";
    }
    index.info.put(id, new CallIndex.Info(module, file, lineAt(method, 0)));
  }

  private static String kindOf(CallSiteReference site) {
    if (site.isStatic()) {
      return "static";
    }
    if (site.isSpecial()) {
      return "special";
    }
    return site.isInterface() ? "interface" : "virtual";
  }

  private static int lineOf(IMethod method, CallSiteReference site) {
    return lineAt(method, site.getProgramCounter());
  }

  private static int lineAt(IMethod method, int bytecodeIndex) {
    try {
      return method.getLineNumber(bytecodeIndex);
    } catch (RuntimeException e) {
      return -1;
    }
  }

  private void log(String message) {
    long seconds = (System.nanoTime() - start) / 1_000_000_000L;
    long heapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20;
    LOG.info("[{}s heap={}MB] {}", String.format("%4d", seconds), heapMb, message);
  }

  private static final class SiteBuilder {
    final String kind;
    final String declared;
    final Set<Integer> lines = new TreeSet<>();
    final Set<String> impls = new LinkedHashSet<>();

    SiteBuilder(String kind, String declared) {
      this.kind = kind;
      this.declared = declared;
    }

    CallIndex.Site toSite(String caller, int maxImpls) {
      List<String> all = new ArrayList<>(impls);
      List<String> kept = all.size() > maxImpls ? all.subList(0, maxImpls) : all;
      return new CallIndex.Site(caller, kind, declared, new ArrayList<>(lines),
          new ArrayList<>(kept), all.size());
    }
  }
}
