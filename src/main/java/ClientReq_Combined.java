//import com.solab.iso8583.*;
//import com.solab.iso8583.parse.ConfigParser;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Properties;
import java.util.Timer;
import java.util.TimerTask;
import java.util.logging.*;

import tj.atms.iso8583.IsoMessage;
import tj.atms.iso8583.IsoType;
import tj.atms.iso8583.IsoValue;
import tj.atms.iso8583.MessageFactory;
import tj.atms.iso8583.parse.ConfigParser;

public class ClientReq_Combined {

    private static final byte[] HEADER = "A4M08000".getBytes(StandardCharsets.UTF_8); //0100
//    private static final byte[] HEADER = "A4M04000".getBytes(StandardCharsets.UTF_8); //0200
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

            FileHandler fh = new FileHandler("CombinedClient.log", true);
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
            messageFactory.setUseBinaryMessages(false);
            messageFactory.setIsoHeader(0x0800, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0810, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0100, new String(HEADER, StandardCharsets.US_ASCII));
            messageFactory.setIsoHeader(0x0110, new String(HEADER, StandardCharsets.US_ASCII));
//            messageFactory.setIsoHeader(0x0200, new String(HEADER, StandardCharsets.US_ASCII));
//            messageFactory.setIsoHeader(0x0210, new String(HEADER, StandardCharsets.US_ASCII));

            try (Socket socket = new Socket(host, port)) {
                OutputStream out = socket.getOutputStream();
                InputStream in = socket.getInputStream();

                // === Sign-On ===
                logger.info("🔐 Sign-On...");
                send0800(messageFactory, socket, "001", out, in);

                // === Echo (301) каждые N мс ===
                Timer echoTimer = new Timer(true);
                echoTimer.scheduleAtFixedRate(new TimerTask() {
                    @Override
                    public void run() {
                        try {
                            logger.info("🔄 Echo Test (301)...");
                            send0800(messageFactory, socket, "301", out, in);
                        } catch (Exception e) {
                            logger.warning("Echo error: " + e.getMessage());
                        }
                    }
                }, echoInterval, echoInterval);

                // === Delay перед 0200 для синхронизации (по желанию можно убрать) ===
                Thread.sleep(3000);

                // === Financial Request ===
                logger.info("💳 Отправка 0200 запроса...");
                send0200(messageFactory, socket, out, in);

                // echo продолжает работать... соединение удерживается через Timer
                Thread.sleep(10000); // задержка для демонстрации

            }

        } catch (Exception e) {
            logger.severe("❌ Ошибка: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void send0800(MessageFactory<IsoMessage> mf, Socket socket, String p70, OutputStream out, InputStream in) throws IOException, ParseException {
        IsoMessage msg = mf.newMessage(0x0800);
        String field7 = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
        String field11 = String.valueOf(System.nanoTime()).substring(0, 6);

        msg.setValue(7, field7, IsoType.NUMERIC, 10);
        msg.setValue(11, field11, IsoType.NUMERIC, 6);
        msg.setValue(70, p70, IsoType.NUMERIC, 3);

        sendAndLog(mf, msg, socket, out, in);
    }

    private static void send0200(MessageFactory<IsoMessage> mf, Socket socket, OutputStream out, InputStream in) throws IOException, ParseException {
        IsoMessage msg = mf.newMessage(0x0100);
//        IsoMessage msg = mf.newMessage(0x0200);

        populateFieldsFromConfig(msg, "fields_vs.properties");
//        populateFieldsFromConfig(msg, "fields.properties");


//        String field7 = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
//        String field11 = String.valueOf(System.nanoTime()).substring(0, 6);
//        String field12 = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"));
//        String field13 = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMdd"));
//
//        msg.setValue(2, "5058270281900927", IsoType.LLVAR,19); //pan
//        msg.setValue(3, "1100000", IsoType.NUMERIC, 7); //processing code-m
//        msg.setValue(4, "000000000020", IsoType.AMOUNT, 12); //tran amount
//        msg.setValue(7, field7, IsoType.NUMERIC, 10); //time -m
//        msg.setValue(11, field11, IsoType.NUMERIC, 6); //stan -m
//        msg.setValue(12, field12, IsoType.NUMERIC, 6); //terminal time
//        msg.setValue(13, field13, IsoType.NUMERIC, 4); //terminal date
//        msg.setValue(18, "6012", IsoType.NUMERIC, 4); //mcc
//        msg.setValue(19, "762", IsoType.NUMERIC, 3); //TJK
//        msg.setValue(22, "012", IsoType.NUMERIC, 3); //pos entry mode -m
//        msg.setValue(23, "000", IsoType.NUMERIC, 3); //MBR
//        msg.setValue(25, "000", IsoType.NUMERIC, 3); //Pos condition code
//        msg.setValue(28, "D00000000", IsoType.ALPHA, 9); //amount fee
//        msg.setValue(32, "439051", IsoType.LLVAR,11); //acqInsIdent atmacq=402801
//        msg.setValue(35, "5058270281900927=25121011101203109999", IsoType.LLVAR,37); //track2 --25121011101203109999
//        msg.setValue(37, "123456789012", IsoType.ALPHA, 12); //rrn -m
//        msg.setValue(41, "TERM1234", IsoType.LLVAR, 16); //termname
//        msg.setValue(43, "USTOD MO TONISTEM             DUSHANBE                      000762Azizbekova 2a                                               DNI                           00220250505NPC       ALF ALIF0000000001           1230000810000120", IsoType.ALPHA, 222); //Card acceptor terminal
//        msg.setValue(49, "972", IsoType.NUMERIC, 3); //currency code
//        msg.setValue(52, "FDB4E948593F80D9", IsoType.BINARY, 8); //PIN
//        msg.setValue(105, "0000000000000000000000000", IsoType.NUMERIC, 25); //Account balance data
//        msg.setValue(121, "001                   1170           1231231230", IsoType.ALPHA, 47); //Additional POS Data
//        msg.setValue(123, "CC=1\u0010DUKPTC=0\u0010IC=762\u0010SPA=1\u0010TC=8\u0010TCE=228\u0010TCE=228\u0010TS3DS=0\u0010TZ=81000", IsoType.LLLVAR, 999); //Miscellaneous transaction attributes
//        msg.setValue(126, "f-126  1170           123123123 ", IsoType.ALPHA, 34); //Additional POS Data
        sendAndLog(mf, msg, socket, out, in);
    }

    private static void sendAndLog(MessageFactory<IsoMessage> mf, IsoMessage msg, Socket socket, OutputStream out, InputStream in) throws IOException, ParseException {
        // 🟢 Лог всех полей запроса в виде таблицы
        logger.info("📋 Поля запроса:");
        logger.info("🟢 MTI: " + Integer.toHexString(msg.getType()));
        for (int i = 2; i <= 128; i++) {
            IsoValue<?> field = msg.getField(i);
            if (field != null) {
                logger.info(String.format("| %-8s | %-40s ", "Field " + i, field.toString()));
            }
        }

        byte[] payload = msg.writeData();
        byte[] fullMessage = new byte[2 + payload.length];
        fullMessage[0] = (byte)((payload.length >> 8) & 0xFF);  // старший байт
        fullMessage[1] = (byte)(payload.length & 0xFF);         // младший байт
        System.arraycopy(payload, 0, fullMessage, 2, payload.length);

        logger.info("📤 Отправка (HEX): " + bytesToHex(fullMessage));
        out.write(fullMessage);
        out.flush();

        byte[] lenBytes = new byte[2];
        in.read(lenBytes);
        int respLength = ((lenBytes[0] & 0xFF) << 8) | (lenBytes[1] & 0xFF); // big-endian

        byte[] responseBody = new byte[respLength];
        int totalRead = 0;
        while (totalRead < respLength) {
            int read = in.read(responseBody, totalRead, respLength - totalRead);
            if (read == -1) throw new IOException("Сервер закрыл соединение");
            totalRead += read;
        }


        IsoMessage parsed = mf.parseMessage(responseBody, 8);
        logger.info("📋 Поля ответа:");
        logger.info("🟢 MTI: " + Integer.toHexString(parsed.getType()));
        for (int i = 2; i <= 128; i++) {
            IsoValue<?> field = parsed.getField(i);
            if (field != null) {
                logger.info(String.format("| %-8s | %-40s ", "Field " + i, field.toString()));
            }
        }
        logger.info("📥 Ответ (HEX): " + bytesToHex(responseBody));
    }
//    Для преобразования в hex
    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }
    // для fields.config файла
    private static void populateFieldsFromConfig(IsoMessage msg, String configPath) throws IOException {
        Properties props = new Properties();
        try (InputStream input = new FileInputStream(configPath)) {
            props.load(input);
        }

        for (String key : props.stringPropertyNames()) {
            int fieldNum = Integer.parseInt(key);
            String[] parts = props.getProperty(key).split("\\|");
            String value = parts[0];
            String type = parts[1];
            int length = Integer.parseInt(parts[2]);

            IsoType isoType = IsoType.valueOf(type);
            String finalValue = switch (value) {
                case "auto" -> generateAutoField(fieldNum);
                default -> value;
            };

            msg.setValue(fieldNum, finalValue, isoType, length);
        }
    }

    private static String generateAutoField(int fieldNum) {
        return switch (fieldNum) {
            case 7 -> LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
            case 11 -> String.valueOf(System.nanoTime()).substring(0, 6);
            case 12 -> LocalDateTime.now().format(DateTimeFormatter.ofPattern("HHmmss"));
            case 13 -> LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMdd"));
//            case 37 -> String.valueOf(System.nanoTime()).substring(0, 12);
//            case 11 -> String.valueOf(System.nanoTime()).substring(0, 6);
            default -> throw new IllegalArgumentException("Auto-generation not supported for field " + fieldNum);
        };
    }

}
