package com.clinicpilot.prescription.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.ZoneId;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

/**
 * Turns a prescription into an A4 PDF. The PDF is produced on request from
 * the saved prescription and is not stored: a signed prescription can no
 * longer change, so the same document comes out every time.
 *
 * <p>Text is set in the standard PDF fonts, which cover English and other
 * Latin-script text. Characters from Indian scripts are not available in
 * those fonts and will not print correctly until a font that has them is
 * bundled with the application.
 */
public final class PrescriptionPdf {

    private PrescriptionPdf() {
    }

    public static byte[] render(PrescriptionDocument document, ZoneId zone) {
        String html = PrescriptionHtml.render(document, zone);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(32_768)) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.useFastMode();
            // No base URL: the document is self-contained and must not load anything external.
            builder.withHtmlContent(html, null);
            builder.withProducer("ClinicPilot");
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("The prescription PDF could not be created", e);
        }
    }
}
