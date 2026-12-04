package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocSigned;
import com.example.oa.business.document.mapper.DocSignedMapper;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.Attribute;
import org.bouncycastle.asn1.ess.ESSCertIDv2;
import org.bouncycastle.asn1.ess.SigningCertificateV2;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.bouncycastle.util.Store;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Calendar;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;

/**
 * 数字签名（PAdES-B-B）与验签。
 * <p>
 * 顺序纪律：**生成 → 盖章 → 签名**。签名之后再对 PDF 做任何写操作（改元数据、重新保存）都会让验签失败。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SignService {

    private final CertService certService;
    private final DocSignedMapper docSignedMapper;

    public record SignResult(byte[] pdf, String signer, Date signedAt, String certFingerprint) {
    }

    public record VerifyResult(boolean valid, String signer, Date signedAt, String certFingerprint, String message) {
    }

    public SignResult sign(byte[] pdf, String signerName, String reason) {
        X509Certificate cert = certService.certificate();
        PrivateKey key = certService.privateKey();
        String cn = signerName == null || signerName.isBlank() ? "OA Document Signer" : signerName;

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ETSI_CADES_DETACHED);
            signature.setName(cn);
            signature.setReason(reason == null ? "公文电子签章" : reason);
            signature.setLocation("OA Platform");
            signature.setSignDate(Calendar.getInstance());

            SignatureInterface signatureInterface = content -> {
                try {
                    return buildCms(content, cert, key);
                } catch (Exception e) {
                    throw new java.io.IOException("构造 CAdES 签名失败", e);
                }
            };
            doc.addSignature(signature, signatureInterface);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.saveIncremental(out);
            return new SignResult(out.toByteArray(), cn, signature.getSignDate().getTime(), certService.fingerprint());
        } catch (Exception e) {
            log.error("签名失败", e);
            throw new BusinessException("签名失败: " + e.getMessage());
        }
    }

    public VerifyResult verify(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<PDSignature> signatures = doc.getSignatureDictionaries();
            if (signatures.isEmpty()) {
                return new VerifyResult(false, null, null, null, "文档未签名");
            }
            PDSignature signature = signatures.get(0);
            byte[] signedContent = signature.getSignedContent(new ByteArrayInputStream(pdf));
            CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(signedContent), signature.getContents());
            SignerInformation signerInfo = cms.getSignerInfos().getSigners().iterator().next();

            Store<X509CertificateHolder> certs = cms.getCertificates();
            if (certs == null) {
                return new VerifyResult(false, signature.getName(), toDate(signature), null, "签名中缺少证书");
            }
            // getMatches 返回的是裸 Collection，泛型信息在 Store 上已丢失，这里显式收拢类型
            java.util.List<X509CertificateHolder> matches = new java.util.ArrayList<>();
            for (Object item : cms.getCertificates().getMatches(signerInfo.getSID())) {
                matches.add((X509CertificateHolder) item);
            }
            if (matches.isEmpty()) {
                return new VerifyResult(false, signature.getName(), toDate(signature), null, "签名中缺少证书");
            }
            X509CertificateHolder holder = matches.get(0);
            boolean ok = signerInfo.verify(new JcaSimpleSignerInfoVerifierBuilder().build(holder));
            X509Certificate cert = new JcaX509CertificateConverter().getCertificate(holder);
            String fingerprint = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
            return new VerifyResult(ok, signature.getName(), toDate(signature), fingerprint,
                    ok ? "签名有效，文档未被篡改" : "验签失败：文档内容与签名时不符");
        } catch (Exception e) {
            log.warn("验签异常: {}", e.getMessage());
            return new VerifyResult(false, null, null, null, "验签异常: " + e.getMessage());
        }
    }

    private Date toDate(PDSignature signature) {
        Calendar calendar = signature.getSignDate();
        return calendar == null ? null : calendar.getTime();
    }

    /** 构造 CAdES detached 签名，并带上 PAdES 要求的 signingCertificateV2 属性 */
    private byte[] buildCms(InputStream content, X509Certificate cert, PrivateKey key) throws Exception {
        CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(key);

        byte[] certHash = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        SigningCertificateV2 signingCertificate = new SigningCertificateV2(
                new ESSCertIDv2[]{new ESSCertIDv2(new AlgorithmIdentifier(NISTObjectIdentifiers.id_sha256), certHash)});
        ASN1EncodableVector attrs = new ASN1EncodableVector();
        attrs.add(new Attribute(PKCSObjectIdentifiers.id_aa_signingCertificateV2,
                new org.bouncycastle.asn1.DERSet(signingCertificate)));

        JcaSignerInfoGeneratorBuilder builder =
                new JcaSignerInfoGeneratorBuilder(new JcaDigestCalculatorProviderBuilder().build());
        builder.setSignedAttributeGenerator(
                new org.bouncycastle.cms.DefaultSignedAttributeTableGenerator(
                        new org.bouncycastle.asn1.cms.AttributeTable(attrs)));
        generator.addSignerInfoGenerator(builder.build(signer, cert));
        generator.addCertificates(new JcaCertStore(List.of(cert)));

        byte[] data = content.readAllBytes();
        CMSSignedData signed = generator.generate(new CMSProcessableByteArray(data), false);
        return signed.getEncoded();
    }

    /** 便于前端展示：签名者 + 时间 + 指纹 */
    public String describe(VerifyResult result) {
        if (result == null) {
            return "";
        }
        return String.format("%s|%s|%s", result.signer(),
                result.signedAt() == null ? "-" : result.signedAt().toString(),
                result.certFingerprint() == null ? "-" : result.certFingerprint().substring(0, 16));
    }

    // ---------- 签名记录（Controller 不再直接碰 mapper） ----------

    /** 落一条签名记录，返回带主键的那条（Controller 要用 id 回给前端） */
    public DocSigned record(DocSigned record) {
        docSignedMapper.insert(record);
        return record;
    }

    public DocSigned requireSigned(Long id) {
        DocSigned record = docSignedMapper.selectById(id);
        if (record == null) {
            throw new BusinessException("签名记录不存在: " + id);
        }
        return record;
    }

    /** 验签后回写状态：VALID / INVALID 由这里定，调用方只给"验签是否通过" */
    public void updateVerifyStatus(DocSigned record, boolean valid) {
        record.setVerifyStatus(valid ? DocSigned.VALID : DocSigned.INVALID);
        docSignedMapper.updateById(record);
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
