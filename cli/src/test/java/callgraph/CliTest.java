package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class CliTest {
  private static final String USAGE = "usage: static <build|list|callees|callers|stacks|path> ... |"
      + " dynamic <stacks|tree|logs> PATTERN --module-dir DIR ... | report --root DIR --module-dir DIR";

  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
  private Logger logger;

  @BeforeEach
  void attachAppender() {
    logger = (Logger) LoggerFactory.getLogger(Cli.class);
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void detachAppender() {
    logger.detachAppender(appender);
  }

  @Test
  void withoutArgumentsTheUsageIsLoggedAndTheExitCodeIsZero() {
    int exitCode = Cli.run(new String[] {});

    assertThat(exitCode).isZero();
    assertThat(messages()).containsExactly(USAGE);
    assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.INFO);
  }

  @Test
  void anUnknownCommandLogsTheUsage() {
    int exitCode = Cli.run(new String[] {"bogus"});

    assertThat(exitCode).isZero();
    assertThat(messages()).containsExactly(USAGE);
  }

  @Test
  void aFailingCommandIsLoggedAsAnErrorAndGivesExitCodeOne() {
    int exitCode = Cli.run(new String[] {"static", "build"});

    assertThat(exitCode).isEqualTo(1);
    assertThat(messages()).containsExactly("static failed: missing --root");
    assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.ERROR);
  }

  private List<String> messages() {
    return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
  }
}
