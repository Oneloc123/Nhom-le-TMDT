package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import java.util.Locale;
import java.util.function.Function;

/** Credentials are server-only. A token and shop ID must always be selected as a pair. */
public final class GhnConfig {
    private GhnConfig() {}

    public record Credentials(String token, String shopId, String environment) {
        public boolean configured() {
            return !token.isBlank() && shopId.matches("[1-9][0-9]*")
                    && ("staging".equals(environment) || "production".equals(environment));
        }
        public String host() {
            if (!configured()) throw new IllegalStateException("Cấu hình GHN chưa hợp lệ.");
            return "production".equals(environment) ? "https://online-gateway.ghn.vn"
                    : "https://dev-online-gateway.ghn.vn";
        }
        @Override public String toString() { return "GHN credentials (redacted)"; }
    }

    public static Credentials checkout() { return resolve(System::getenv, "CHECKOUT"); }
    public static Credentials tracking() { return resolve(System::getenv, "TRACKING"); }

    static Credentials resolve(Function<String,String> env, String scope) {
        String commonEnvironment = value(env, "GHN_ENV");
        String environment;
        // One dedicated GHN account for preview, polling and webhook verification.
        // Ignore retired common credentials; never combine credentials across accounts.
        String token = value(env,"GHN_CHECKOUT_TOKEN");
        String shop = value(env,"GHN_CHECKOUT_SHOP_ID");
        String checkoutEnvironment = value(env,"GHN_CHECKOUT_ENV");
        environment = checkoutEnvironment.isEmpty() ? commonEnvironment : checkoutEnvironment;
        environment = environment.isEmpty() ? "staging" : environment.toLowerCase(Locale.ROOT);
        return new Credentials(token,shop,environment);
    }

    private static String value(Function<String,String> env, String key) {
        String value = env.apply(key);
        return value == null ? "" : value.strip();
    }
}
