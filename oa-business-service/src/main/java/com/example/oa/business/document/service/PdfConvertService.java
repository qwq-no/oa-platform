package com.example.oa.business.document.service;

import com.example.oa.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * docx → PDF，调用 Gotenberg 容器（内含 LibreOffice）。
 * <p>
 * 不自己做转换：版式保真依赖 LibreOffice，自己拼 PDF 只能得到"文字对、版式错"的结果。
 */
@Slf4j
@Service
public class PdfConvertService {

    @Value("${document.gotenberg.url:http://localhost:3000}")
    private String gotenbergUrl;

    @Value("${document.gotenberg.timeout-seconds:60}")
    private int timeoutSeconds;

    public byte[] docxToPdf(byte[] docx, String fileName) {
        String boundary = "----oa" + UUID.randomUUID().toString().replace("-", "");
        try {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Disposition: form-data; name=\"files\"; filename=\"" + fileName + "\"\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            body.write("Content-Type: application/vnd.openxmlformats-officedocument.wordprocessingml.document\r\n\r\n"
                    .getBytes(StandardCharsets.UTF_8));
            body.write(docx);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(gotenbergUrl + "/forms/libreoffice/convert"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                    .build();

            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new BusinessException("PDF 转换失败，服务返回 " + response.statusCode());
            }
            byte[] pdf = response.body();
            if (pdf.length < 5 || pdf[0] != '%') {
                throw new BusinessException("PDF 转换结果不是有效文件");
            }
            return pdf;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用 Gotenberg 失败", e);
            throw new BusinessException("PDF 转换服务不可用，请确认 Gotenberg 容器已启动");
        }
    }
}
