package tz.com.microfinace.selfService.services;

/** Reaches the package-private screen helper of the USSD service. */
final class UssdServiceTestHelper {
    private UssdServiceTestHelper() {
    }

    static String fit(String s) {
        try {
            var m = tz.com.microfinace.channelGateway.services.UssdService.class.getDeclaredMethod("fit", String.class);
            m.setAccessible(true);
            return (String) m.invoke(null, s);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
