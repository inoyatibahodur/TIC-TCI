//import com.solab.iso8583.IsoMessage;
//import com.solab.iso8583.IsoType;
//import com.solab.iso8583.IsoValue;
//import com.solab.iso8583.MessageFactory;
//import com.solab.iso8583.parse.ConfigParser;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Properties;
import java.util.logging.*;

import tj.atms.iso8583.IsoMessage;
import tj.atms.iso8583.IsoType;
import tj.atms.iso8583.IsoValue;
import tj.atms.iso8583.MessageFactory;
import tj.atms.iso8583.parse.ConfigParser;
public class ClientReq_0800 {

    private static final byte[] HEADER = "A4M01000".getBytes(StandardCharsets.UTF_8);
    private static volatile boolean running = true;
    private static final Logger logger = Logger.getLogger("Iso8583Log");

    public static void main(String[] args) {
        try {
            Properties props = new Properties();
            try (InputStream input = new FileInputStream("config.properties")) {
                props.load(input);
            }

            String host = props.getProperty("host", "127.0.0.1");
            int port = Integer.parseInt(props.getProperty("port", "8092"));
            int echoInterval = Integer.parseInt(props.getProperty("echo.interval.ms", "10000"));
            int reconnectDelay = Integer.parseInt(props.getProperty("reconnect.delay.ms", "5000"));
            String logLevelStr = props.getProperty("log.level", "INFO").toUpperCase();

            Level logLevel = switch (logLevelStr) {
                case "TRACE" -> CustomLogLevel.TRACE;
                case "DEBUG" -> CustomLogLevel.DEBUG;
                case "FATAL" -> CustomLogLevel.FATAL;
                case "INFO" -> Level.INFO;
                case "WARN" -> Level.WARNING;
                case "ERROR" -> Level.SEVERE;
                case "OFF" -> Level.OFF;
                case "ALL" -> Level.ALL;
                default -> Level.INFO;
            };

            FileHandler fh = new FileHandler("TicClient(800).log", true);
            fh.setFormatter(new SimpleFormatter() {
                private static final String FORMAT = "%1$tF %1$tT [%2$s] %3$s %n";

                @Override
                public synchronized String format(LogRecord lr) {
                    return String.format(FORMAT,
                            new java.util.Date(lr.getMillis()),
                            lr.getLevel().getLocalizedName(),
                            lr.getMessage()
                    );
                }
            });
            logger.addHandler(fh);
            logger.setUseParentHandlers(false);
            logger.setLevel(logLevel);

            MessageFactory<IsoMessage> messageFactory = ConfigParser.createFromClasspathConfig("MTI.xml");
            messageFactory.setUseBinaryMessages(false); // ASCII вместо бинарного
            messageFactory.setIsoHeader(0x0800, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0810, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0200, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0210, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0301, new String(HEADER, StandardCharsets.US_ASCII));

            while (true) {
                try (Socket socket = new Socket(host, port)) {
                    OutputStream out = socket.getOutputStream();
                    InputStream in = socket.getInputStream();

                    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                        try {
                            logger.info("\n🚪 Завершение. Отправка Sign-Off...");
                            sendMessage(messageFactory, socket, "002", out, in);
                        } catch (Exception e) {
                            logger.warning("Не удалось отправить Sign-Off: " + e.getMessage());
                        }
                    }));

                    logger.info("🔐 Попытка соединения. Sign-On...");
                    sendMessage(messageFactory, socket, "001", out, in);

                    while (running) {
                        Thread.sleep(echoInterval);
                        logger.info("🔄 Echo Test...");
                        sendMessage(messageFactory, socket, "301", out, in);
                    }
                    ClientReq_0200 clientReq_0200 = new ClientReq_0200(socket);
                    clientReq_0200.init(); // send request 0200

                } catch (IOException e) {
                    logger.warning("⚠️ Потеря соединения: " + e.getMessage());
                    Thread.sleep(reconnectDelay);
                }
            }
        } catch (Exception e) {
            logger.severe("❌ Фатальная ошибка: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void sendMessage(MessageFactory<IsoMessage> mf, Socket socket, String p70, OutputStream out, InputStream in) throws IOException, ParseException {
        IsoMessage msg = mf.newMessage(0x0800);
        String field7 = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
        String field11 = String.valueOf(System.nanoTime()).substring(0, 6);

        msg.setValue(7, field7, IsoType.NUMERIC, 10);
        msg.setValue(11, field11, IsoType.NUMERIC, 6);
        msg.setValue(70, p70, IsoType.NUMERIC, 3);

        // 🟢 Лог всех полей запроса в виде таблицы
        logger.info("📋 Поля запроса:");
        logger.info("\uD83D\uDFE2 MTI: " + Integer.toHexString(msg.getType()));
        for (int i = 2; i <= 128; i++) {
            IsoValue<?> field = msg.getField(i);
            if (field != null) {
                logger.info(String.format("| %-8s | %-40s ", "Field " + i, field.toString()));
            }
        }

        // Добавляем 2 байта длины в формате LITTLE-ENDIAN and BIG-ENDIAN
        byte[] payload = msg.writeData();
        byte[] fullMessage = new byte[2 + payload.length];
// 👉 Little-endian: -- (5)L1 L2 <###>
//        fullMessage[0] = (byte) (payload.length & 0xFF);
//        fullMessage[1] = (byte) ((payload.length >> 8) & 0xFF);
// 👉 Big-endian: -- (6)L2 L1 <###>
        fullMessage[0] = (byte)((payload.length >> 8) & 0xFF);  // старший байт
        fullMessage[1] = (byte)(payload.length & 0xFF);         // младший байт
        System.arraycopy(payload, 0, fullMessage, 2, payload.length);

        // 📤 Лог отправляемого сообщения (в HEX)
        logger.info("📤 Отправка (HEX): " + bytesToHex(fullMessage));
        out.write(fullMessage);
        out.flush();

        byte[] lenBytes = new byte[2];
        in.read(lenBytes);
//        int respLength = (lenBytes[0] & 0xFF) | ((lenBytes[1] & 0xFF) << 8); // little-endian
        int respLength = ((lenBytes[0] & 0xFF) << 8) | (lenBytes[1] & 0xFF); // big-endian

        byte[] responseBody = new byte[respLength];
        int totalRead = 0;
        while (totalRead < respLength) {
            int read = in.read(responseBody, totalRead, respLength - totalRead);
            if (read == -1) throw new IOException("Сервер закрыл соединение");
            totalRead += read;
        }

        IsoMessage parsed = mf.parseMessage(responseBody, 8);
//        logger.info("✅ Ответ на P70=" + p70);
//        logger.info("MTI: " + Integer.toHexString(parsed.getType()));
//        logger.info("Field 39: " + parsed.getField(39));
//        logger.info("Field 70: " + parsed.getField(70));

        // 🔍 Лог всех присутствующих полей (ответа) в виде таблицы
//        logger.info("✅ Ответ на P70=" + p70);
//        logger.info("MTI (HEX): " + String.format("%04X", parsed.getType()));
//        logger.info("MTI (ASCII): " + new String(new byte[] {
//                (byte)((parsed.getType() >> 12) + '0'),
//                (byte)(((parsed.getType() >> 8) & 0xF) + '0'),
//                (byte)(((parsed.getType() >> 4) & 0xF) + '0'),
//                (byte)((parsed.getType() & 0xF) + '0')
//        }, StandardCharsets.US_ASCII));

        // 🔍 Лог всех присутствующих полей (ответа) в виде таблицы
        logger.info("📋 Поля ответа:");
        logger.info("\uD83D\uDFE2 MTI: " + Integer.toHexString(parsed.getType()));
        for (int i = 2; i <= 128; i++) {
            IsoValue<?> field = parsed.getField(i);
            if (field != null) {
                logger.info(String.format("| %-8s | %-40s ", "Field " + i, field.toString()));
            }
        }
        logger.info("📥 Ответ (HEX): " + bytesToHex(responseBody));
    }
//        logger.info("📥 Ответ (HEX): " + bytesToHex(responseBody));


    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }
}
