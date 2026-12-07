package callgraph.it;

/** What a Maven run inside the container left: its exit code and everything it printed. */
record MavenResult(int exitCode, String output) {}
