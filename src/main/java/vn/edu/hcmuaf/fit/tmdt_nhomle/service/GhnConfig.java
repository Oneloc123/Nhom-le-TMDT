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
        String prefix = "GHN_" + scope + "_";
        String scopedToken = value(env, prefix+"TOKEN");
        String scopedShop = value(env, prefix+"SHOP_ID");
        String commonEnvironment = value(env, "GHN_ENV");
        String scopedEnvironment = value(env, prefix+"ENV");
        String environment = scopedEnvironment.isEmpty() ? commonEnvironment : scopedEnvironment;
        environment = environment.isEmpty() ? "staging" : environment.toLowerCase(Locale.ROOT);
        // Checkout has its own account. Never fall back to the tracking/shared credentials.
        // An incomplete scoped pair must not silently mix with another account.
        if ("CHECKOUT".equals(scope) || !scopedToken.isEmpty() || !scopedShop.isEmpty() || !scopedEnvironment.isEmpty())
            return new Credentials(scopedToken, scopedShop, environment);

        String token = value(env,"GHN_TOKEN"), shop = value(env,"GHN_SHOP_ID");
        if (!token.isEmpty() || !shop.isEmpty()) return new Credentials(token,shop,environment);
        // Compatibility for deployments that still use the original variable names.
        return new Credentials(value(env,"GHN_KEY"),value(env,"GHN_SHOPID"),environment);
    }

    private static String value(Function<String,String> env, String key) {
        String value = env.apply(key);
        return value == null ? "" : value.strip();
    }
}
