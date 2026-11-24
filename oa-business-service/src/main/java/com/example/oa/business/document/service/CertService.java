package com.example.oa.business.document.service;

import com.example.oa.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HexFormat;

/**
 * 签名证书管理。
 * <p>
 * 毕设用**自签证书**：能签、能验、能演示"改一个字节验签失败"，
 * 正式部署换成 CA 签发的证书即可，代码不用改（只换 keystore）。
 */
@Slf4j
@Service
public class CertService {

    private static final String ALIAS = "oa-doc-signer";
    private static final char[] PASSWORD = "oa-signer-pass".toCharArray();

    @Value("${document.sign.cert-path:./data/document/certs/signer.p12}")
    private String certPath;

    @Value("${document.sign.subject:CN=OA Document Signer, O=OA Platform, C=CN}")
    private String subject;

    private volatile KeyStore keyStore;

    /** 证书指纹（SHA-256），入库用于说明"用哪张证书签的" */
    public String fingerprint() {
        try {
            X509Certificate cert = certificate();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(cert.getEncoded()));
        } catch (Exception e) {
            throw new BusinessException("读取证书指纹失败");
        }
    }

    public X509Certificate certificate() {
        try {
            return (X509Certificate) store().getCertificate(ALIAS);
        } catch (Exception e) {
            throw new BusinessException("读取签名证书失败: " + e.getMessage());
        }
    }

    public PrivateKey privateKey() {
        try {
            return (PrivateKey) store().getKey(ALIAS, PASSWORD);
        } catch (Exception e) {
            throw new BusinessException("读取签名私钥失败: " + e.getMessage());
        }
    }

    private KeyStore store() {
        if (keyStore != null) {
            return keyStore;
        }
        synchronized (this) {
            if (keyStore != null) {
                return keyStore;
            }
            try {
                Path path = Paths.get(certPath).toAbsolutePath();
                KeyStore ks = KeyStore.getInstance("PKCS12");
                if (Files.exists(path)) {
                    try (var in = Files.newInputStream(path)) {
                        ks.load(in, PASSWORD);
                    }
                } else {
                    ks.load(null, null);
                    generate(ks);
                    Files.createDirectories(path.getParent());
                    try (OutputStream out = Files.newOutputStream(path)) {
                        ks.store(out, PASSWORD);
                    }
                    log.info("已生成自签证书: {}", path);
                }
                keyStore = ks;
                return ks;
            } catch (Exception e) {
                throw new BusinessException("初始化签名证书失败: " + e.getMessage());
            }
        }
    }

    private void generate(KeyStore ks) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();

        Instant now = Instant.now();
        X500Name name = new X500Name(subject);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name,
                BigInteger.valueOf(now.toEpochMilli()),
                Date.from(now.minus(1, ChronoUnit.DAYS)),
                Date.from(now.plus(730, ChronoUnit.DAYS)),
                name,
                keyPair.getPublic());

        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate());
        X509CertificateHolder holder = builder.build(signer);
        Certificate cert = new JcaX509CertificateConverter().getCertificate(holder);

        ks.setKeyEntry(ALIAS, keyPair.getPrivate(), PASSWORD, new Certificate[]{cert});
    }
}
