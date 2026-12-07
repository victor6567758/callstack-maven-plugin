package callgraph.maven;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * JVM arguments that attach the recorder to a test JVM.
 *
 * @param agentJar the AspectJ weaver, which is the agent and weaves the probe into the classes
 * @param aopConfig the weaving configuration file
 * @param rawDirectory where the aggregated recordings are written
 * @param logLevel smallest level of the log events that are recorded, or OFF
 * @param addOpens open java.lang to the weaver; Java 17 and later refuse its reflective access
 *     otherwise, Java 8 does not know the option
 */
record AgentSettings(Path agentJar, Path aopConfig, Path rawDirectory, int queueSize,
    boolean addOpens, String logLevel) {
  static final String ADD_OPENS = "--add-opens=java.base/java.lang=ALL-UNNAMED";

  List<String> arguments() {
    List<String> arguments = new ArrayList<>();
    if (addOpens) {
      arguments.add(ADD_OPENS);
    }
    arguments.add("-javaagent:" + agentJar);
    arguments.add("-Dorg.aspectj.weaver.loadtime.configuration=file:" + aopConfig);
    arguments.add("-Dkieker.monitoring.writer=callgraph.dynamic.AggregatingWriter");
    arguments.add("-Dkieker.callgraph.out=" + rawDirectory);
    arguments.add("-Dkieker.callgraph.logLevel=" + logLevel);
    arguments.add("-Dkieker.monitoring.core.controller.WriterController.RecordQueueFQN="
        + "java.util.concurrent.ArrayBlockingQueue");
    arguments.add("-Dkieker.monitoring.core.controller.WriterController.RecordQueueSize="
        + queueSize);
    return arguments;
  }

  String argLine() {
    return String.join(" ", arguments());
  }
}
