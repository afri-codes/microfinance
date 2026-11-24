package tz.com.microfinace.openBanking.services;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.*;

/**
 * Just enough JOSE for FAPI 2.0 (security guide): compact JWS with ES256, keys as JWK (EC P-256), the RFC 7638
 * thumbprint DPoP binds tokens to, and SHA-256 helpers. Only ES256 is accepted; "none" and anything else is refused.
 */
public final class Jose {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Base64.Decoder B64 = Base64.getUrlDecoder();
    private static final Base64.Encoder B64E = Base64.getUrlEncoder().withoutPadding();

    private Jose() {
    }

    public record Jws(Map<String, Object> header, Map<String, Object> claims, byte[] signingInput, byte[] signature) {
        public String claim(String name) {
            Object v = claims.get(name);
            return v == null ? null : v.toString();
        }

        public long longClaim(String name) {
            Object v = claims.get(name);
            return v instanceof Number n ? n.longValue() : v == null ? 0 : Long.parseLong(v.toString());
        }
    }

    @SuppressWarnings("unchecked")
    public static Jws parse(String compact) {
        if (compact == null) throw new IllegalArgumentException("missing JWT");
        String[] p = compact.trim().split("\\.");
        if (p.length != 3) throw new IllegalArgumentException("not a signed JWT");
        try {
            Map<String, Object> h = JSON.readValue(B64.decode(p[0]), Map.class), c = JSON.readValue(B64.decode(p[1]), Map.class);
            return new Jws(h, c, (p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII), B64.decode(p[2]));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("unreadable JWT");
        }
    }

    /** Verifies an ES256 signature with an EC P-256 JWK. */
    public static boolean verify(Jws jws, Map<String, Object> jwk) {
        if (!"ES256".equals(jws.header().get("alg"))) return false;
        try {
            Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initVerify(publicKey(jwk));
            s.update(jws.signingInput());
            return s.verify(jws.signature());
        } catch (GeneralSecurityException | RuntimeException e) {
            return false;
        }
    }

    public static ECPublicKey publicKey(Map<String, Object> jwk) throws GeneralSecurityException {
        if (!"EC".equals(jwk.get("kty")) || !"P-256".equals(jwk.get("crv"))) throw new GeneralSecurityException("only EC P-256 keys");
        AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec spec = params.getParameterSpec(ECParameterSpec.class);
        ECPoint w = new ECPoint(new BigInteger(1, B64.decode((String) jwk.get("x"))), new BigInteger(1, B64.decode((String) jwk.get("y"))));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, spec));
    }

    /** RFC 7638 JWK thumbprint of an EC key. */
    public static String thumbprint(Map<String, Object> jwk) {
        String canonical = "{\"crv\":\"" + jwk.get("crv") + "\",\"kty\":\"" + jwk.get("kty") + "\",\"x\":\"" + jwk.get("x") + "\",\"y\":\"" + jwk.get("y") + "\"}";
        return sha256b64(canonical);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> keys(String jwksJson) {
        Map<String, Object> jwks = JSON.readValue(jwksJson, Map.class);
        Object keys = jwks.get("keys");
        if (!(keys instanceof List<?> l) || l.isEmpty()) throw new IllegalArgumentException("a JWKS has a non-empty keys array");
        return (List<Map<String, Object>>) keys;
    }

    public static String sha256b64(String s) {
        try {
            return B64E.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String random(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return B64E.encodeToString(b);
    }
}
