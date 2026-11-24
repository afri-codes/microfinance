package tz.com.microfinace.documentGeneration.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.DERSet;
import org.bouncycastle.asn1.cms.Attribute;
import org.bouncycastle.asn1.cms.AttributeTable;
import org.bouncycastle.asn1.ess.ESSCertIDv2;
import org.bouncycastle.asn1.ess.SigningCertificateV2;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.*;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.DefaultSignatureAlgorithmIdentifierFinder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.util.Store;
import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tz.com.microfinace.documentGeneration.entities.SigningKey;
import tz.com.microfinace.documentGeneration.repositories.SigningKeyRepository;
import tz.com.microfinace.keySecrets.services.FieldCrypto;
import tz.com.microfinace.keySecrets.services.VaultClient;

import java.io.*;
import java.math.BigInteger;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * The institution's electronic seal on its documents (E-20, BP-21): a PAdES baseline signature (ETSI.CAdES.detached, with
 * the signing-certificate-v2 attribute) over the whole signed offer, made with the institution's ECDSA P-256 key. With
 * Vault the key is created in Transit, never leaves it, and Vault makes each signature; otherwise a local key, encrypted
 * with the institution's data key, is used (development and tests). The certificate is self-issued in the institution's
 * name; an institution with a certificate from a qualified trust service provider replaces it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentSigner {
    static final String SHA256_ECDSA = "SHA256withECDSA";

    private final SigningKeyRepository keyRepository;
    private final VaultClient vault;

    public record Verification(boolean signed, boolean intact, String signer, Date signedAt) {
    }

    /** Signs the PDF as the institution; returns the signed PDF (an incremental update of the input). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public byte[] seal(UUID tenantId, String institution, String countryCode, byte[] pdf, String reason) {
        SigningKey key = activeKey(tenantId, institution, countryCode);
        X509CertificateHolder cert = certificate(key.getCertificatePem());
        try (PDDocument doc = PDDocument.load(pdf); ByteArrayOutputStream out = new ByteArrayOutputStream(); SignatureOptions options = new SignatureOptions()) {
            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(COSName.getPDFName("ETSI.CAdES.detached"));
            signature.setName(institution);
            signature.setReason(reason);
            signature.setSignDate(Calendar.getInstance());
            options.setPreferredSignatureSize(16_384);
            doc.addSignature(signature, content -> cms(key, cert, content.readAllBytes()), options);
            doc.saveIncremental(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Whether the PDF carries a signature and the signed bytes are unchanged, and by whom. */
    public static Verification verify(byte[] pdf) {
        try (PDDocument doc = PDDocument.load(pdf)) {
            List<PDSignature> signatures = doc.getSignatureDictionaries();
            if (signatures.isEmpty()) return new Verification(false, false, null, null);
            PDSignature s = signatures.get(signatures.size() - 1);
            CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(s.getSignedContent(pdf)), s.getContents(pdf));
            SignerInformation signer = cms.getSignerInfos().getSigners().iterator().next();
            @SuppressWarnings({"unchecked", "rawtypes"}) Store<X509CertificateHolder> certs = (Store) cms.getCertificates();
            @SuppressWarnings("unchecked") X509CertificateHolder cert = (X509CertificateHolder) ((Collection) certs.getMatches((org.bouncycastle.util.Selector) signer.getSID())).iterator().next();
            boolean intact = signer.verify(new JcaSimpleSignerInfoVerifierBuilder().build(cert));
            return new Verification(true, intact, cert.getSubject().toString(), s.getSignDate() == null ? null : s.getSignDate().getTime());
        } catch (Exception e) {
            return new Verification(true, false, null, null);
        }
    }

    // ---------------------------------------------------------------- keys and certificate

    SigningKey activeKey(UUID tenantId, String institution, String countryCode) {
        Optional<SigningKey> existing = keyRepository.findFirstByTenantIdAndStatusOrderByCreatedAtDesc(tenantId, SigningKey.Status.ACTIVE);
        if (existing.isPresent() && existing.get().getValidUntil().isAfter(LocalDateTime.now().plusDays(30))) return existing.get();
        existing.ifPresent(k -> {
            k.setStatus(SigningKey.Status.RETIRED);
            keyRepository.save(k);
        });
        SigningKey k = new SigningKey();
        k.setTenantId(tenantId);
        PublicKey publicKey;
        try {
            if (vault.enabled()) {
                String name = "mf-sign-" + tenantId;
                vault.createSigningKey(name);
                k.setKeyRef("vault:transit/" + name);
                publicKey = publicKey(vault.signingPublicKey(name));
            } else {
                KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
                g.initialize(new ECGenParameterSpec("secp256r1"));
                KeyPair pair = g.generateKeyPair();
                k.setKeyRef("local");
                String pkcs8 = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
                FieldCrypto crypto = FieldCrypto.get();
                k.setPrivateKeyEnc(crypto == null ? "plain:" + pkcs8 : crypto.encrypt(tenantId, "documentSigning.privateKey", pkcs8));
                publicKey = pair.getPublic();
            }
            LocalDateTime from = LocalDateTime.now(), until = from.plusYears(3);
            X500NameBuilder dn = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, institution).addRDN(BCStyle.O, institution);
            if (countryCode != null && countryCode.length() == 2) dn.addRDN(BCStyle.C, countryCode.toUpperCase(Locale.ROOT));
            X500Name name = dn.build();
            JcaX509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(name, new BigInteger(64, new SecureRandom()).abs().add(BigInteger.ONE),
                    Date.from(from.atZone(ZoneId.systemDefault()).toInstant()), Date.from(until.atZone(ZoneId.systemDefault()).toInstant()), name, publicKey);
            b.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
            b.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
            k.setCertificatePem(pem("CERTIFICATE", b.build(signer(k)).getEncoded()));
            k.setValidUntil(until);
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Could not create the institution's signing key: " + e.getMessage(), e);
        }
        log.info("DOCUMENT_SIGNING key created for tenant {} ({})", tenantId, k.getKeyRef());
        return keyRepository.save(k);
    }

    /** Signs whatever is written to it, with the institution's key: in Vault, or locally. */
    ContentSigner signer(SigningKey k) {
        AlgorithmIdentifier alg = new DefaultSignatureAlgorithmIdentifierFinder().find(SHA256_ECDSA);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        return new ContentSigner() {
            @Override
            public AlgorithmIdentifier getAlgorithmIdentifier() {
                return alg;
            }

            @Override
            public OutputStream getOutputStream() {
                return buffer;
            }

            @Override
            public byte[] getSignature() {
                byte[] data = buffer.toByteArray();
                buffer.reset();
                if (k.getKeyRef().startsWith("vault:transit/")) return vault.sign(k.getKeyRef().substring("vault:transit/".length()), data);
                try {
                    Signature s = Signature.getInstance(SHA256_ECDSA);
                    s.initSign(privateKey(k));
                    s.update(data);
                    return s.sign();
                } catch (GeneralSecurityException e) {
                    throw new IllegalStateException("Signing failed: " + e.getMessage(), e);
                }
            }
        };
    }

    /** CMS SignedData over the signed byte ranges, detached, with signing-certificate-v2 (PAdES baseline B). */
    private byte[] cms(SigningKey key, X509CertificateHolder cert, byte[] content) throws IOException {
        try {
            ESSCertIDv2 id = new ESSCertIDv2(new AlgorithmIdentifier(NISTObjectIdentifiers.id_sha256), MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
            ASN1EncodableVector attrs = new ASN1EncodableVector();
            attrs.add(new Attribute(PKCSObjectIdentifiers.id_aa_signingCertificateV2, new DERSet(new SigningCertificateV2(new ESSCertIDv2[]{id}))));
            SignerInfoGenerator info = new SignerInfoGeneratorBuilder(new JcaDigestCalculatorProviderBuilder().build())
                    .setSignedAttributeGenerator(new DefaultSignedAttributeTableGenerator(new AttributeTable(attrs)))
                    .build(signer(key), cert);
            CMSSignedDataGenerator g = new CMSSignedDataGenerator();
            g.addSignerInfoGenerator(info);
            g.addCertificate(cert);
            return g.generate(new CMSProcessableByteArray(content), false).getEncoded();
        } catch (Exception e) {
            throw new IOException("Could not sign the document: " + e.getMessage(), e);
        }
    }

    private PrivateKey privateKey(SigningKey k) throws GeneralSecurityException {
        String stored = k.getPrivateKeyEnc();
        String pkcs8;
        if (stored.startsWith("plain:")) pkcs8 = stored.substring(6);
        else {
            FieldCrypto crypto = FieldCrypto.get();
            if (crypto == null) throw new IllegalStateException("Field encryption is not available to open the signing key");
            pkcs8 = crypto.decrypt(k.getTenantId(), "documentSigning.privateKey", stored);
        }
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pkcs8)));
    }

    private static PublicKey publicKey(String pem) throws IOException, GeneralSecurityException {
        try (PEMParser p = new PEMParser(new StringReader(pem))) {
            Object o = p.readObject();
            byte[] der = o instanceof org.bouncycastle.asn1.x509.SubjectPublicKeyInfo info ? info.getEncoded() : p.readPemObject().getContent();
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        }
    }

    private static X509CertificateHolder certificate(String pem) {
        try (PEMParser p = new PEMParser(new StringReader(pem))) {
            return (X509CertificateHolder) p.readObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String pem(String type, byte[] der) throws IOException {
        StringWriter s = new StringWriter();
        try (PemWriter w = new PemWriter(s)) {
            w.writeObject(new PemObject(type, der));
        }
        return s.toString();
    }
}
