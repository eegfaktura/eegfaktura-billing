package org.vfeeg.eegfaktura.billing.support;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * The lines one logger writes. Per test: {@code @RegisterExtension final LogCapture log = new LogCapture(X.class);}
 * attaches before and detaches after each test. Around one call: {@link #during}.
 */
public final class LogCapture implements BeforeEachCallback, AfterEachCallback {

    private final Logger logger;
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    public LogCapture(Class<?> source) {
        this(LoggerFactory.getLogger(source));
    }

    public LogCapture(org.slf4j.Logger logger) {
        this.logger = (Logger) logger;
    }

    /** The lines {@code source}'s logger writes while {@code action} runs. */
    public static List<ILoggingEvent> during(Class<?> source, Runnable action) {
        LogCapture capture = new LogCapture(source);
        capture.attach();
        try {
            action.run();
        } finally {
            capture.detach();
        }
        return capture.lines();
    }

    public List<ILoggingEvent> lines() {
        return appender.list;
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        attach();
    }

    @Override
    public void afterEach(ExtensionContext context) {
        detach();
    }

    private void attach() {
        appender.list.clear();
        appender.start();
        logger.addAppender(appender);
    }

    private void detach() {
        logger.detachAppender(appender);
        appender.stop();
    }
}
