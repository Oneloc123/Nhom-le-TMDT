package vn.edu.hcmuaf.fit.tmdt_nhomle.db;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class DbConfig {

    private static final String DEFAULT_HOST = "localhost";
    private static final String DEFAULT_PORT = "3306";
    private static final String DEFAULT_NAME = "printkraft";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASSWORD = "";

    private final String host;
    private final int port;
    private final String database;
    private final String user;
    private final String password;

    private static volatile DbConfig instance;

    private DbConfig() {
        Properties fileProps = loadClasspathProperties();
        String external = System.getenv("PK_DB_CONFIG");
        if (external != null && !external.isBlank()) {
            Properties externalProps = loadFileProperties(Path.of(external.trim()));
            if (externalProps != null) {
                fileProps.putAll(externalProps);
            }
        }

        this.host = envOrProp("PK_DB_HOST", "db.host", fileProps, DEFAULT_HOST);
        this.port = parseIntSafe(envOrProp("PK_DB_PORT", "db.port", fileProps, DEFAULT_PORT), 3306);
        this.database = envOrProp("PK_DB_NAME", "db.name", fileProps, DEFAULT_NAME);
        this.user = envOrProps("PK_DB_USER", fileProps, DEFAULT_USER, "db.user", "db.username");
        this.password = envOrProps("PK_DB_PASSWORD", fileProps, DEFAULT_PASSWORD, "db.password", "db.pass");
    }

    public static DbConfig get() {
        if (instance == null) {
            synchronized (DbConfig.class) {
                if (instance == null) {
                    instance = new DbConfig();
                }
            }
        }
        return instance;
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    public String database() {
        return database;
    }

    public String user() {
        return user;
    }

    public String password() {
        return password;
    }

    public String jdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC"
                + "&serverTimezone=UTC&allowMultiQueries=false"
                + "&sslMode=PREFERRED&allowPublicKeyRetrieval=true";
    }

    public String describe() {
        return database + "@" + host + ":" + port + " (user=" + user + ")";
    }

    private static String envOrProp(String envKey, String propKey, Properties props, String defaultValue) {
        return envOrProps(envKey, props, defaultValue, propKey);
    }

    private static String envOrProps(String envKey, Properties props, String defaultValue, String... propKeys) {
        String env = System.getenv(envKey);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        for (String propKey : propKeys) {
            String prop = props.getProperty(propKey);
            if (prop != null && !prop.isBlank()) {
                return prop.trim();
            }
        }
        return defaultValue;
    }

    private static Properties loadClasspathProperties() {
        Properties props = new Properties();
        try (InputStream in = DbConfig.class.getClassLoader().getResourceAsStream("db.properties")) {
            if (in != null) {
                props.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            System.getLogger(DbConfig.class.getName())
                    .log(System.Logger.Level.WARNING, "Không đọc được db.properties từ classpath.", e);
        }
        return props;
    }

    private static Properties loadFileProperties(Path path) {
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException e) {
            System.getLogger(DbConfig.class.getName())
                    .log(System.Logger.Level.WARNING, "Không đọc được file cấu hình DB: " + path, e);
        }
        return props;
    }

    private static int parseIntSafe(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
