import java.util.logging.Level;

public class CustomLogLevel extends Level {
    public static final Level TRACE = new CustomLogLevel("TRACE", Level.FINE.intValue() - 100);
    public static final Level DEBUG = new CustomLogLevel("DEBUG", Level.FINE.intValue() - 50);
    public static final Level FATAL = new CustomLogLevel("FATAL", Level.SEVERE.intValue() + 100);

    protected CustomLogLevel(String name, int value) {
        super(name, value);
    }
}