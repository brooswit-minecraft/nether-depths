import java.nio.file.Path;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordingFile;

/** Prints one line per execution sample, thread name then frames innermost first, tab separated; never holds the recording in memory. */
public final class JfrStacks {
    public static void main(String[] args) throws Exception {
        try (RecordingFile file = new RecordingFile(Path.of(args[0]))) {
            while (file.hasMoreEvents()) {
                RecordedEvent event = file.readEvent();
                if (!event.getEventType().getName().equals("jdk.ExecutionSample") || event.getStackTrace() == null
                        || event.getThread("sampledThread") == null) {
                    continue;
                }
                StringBuilder line = new StringBuilder().append(event.getThread("sampledThread").getJavaName());
                for (RecordedFrame frame : event.getStackTrace().getFrames()) {
                    line.append('\t').append(frame.getMethod().getType().getName()).append('#').append(frame.getMethod().getName());
                }
                System.out.println(line);
            }
        }
    }
}
