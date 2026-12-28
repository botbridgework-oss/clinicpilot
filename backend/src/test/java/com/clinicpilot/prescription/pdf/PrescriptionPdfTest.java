package com.clinicpilot.prescription.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.clinicpilot.prescription.pdf.PrescriptionDocument.Clinic;
import com.clinicpilot.prescription.pdf.PrescriptionDocument.Doctor;
import com.clinicpilot.prescription.pdf.PrescriptionDocument.Item;
import com.clinicpilot.prescription.pdf.PrescriptionDocument.PatientInfo;

/**
 * Renders real PDFs and reads them back: page size, page count and the text
 * on each page. No database. Every name, number and medicine line here is
 * synthetic test data, not clinical guidance.
 */
class PrescriptionPdfTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private static final Clinic CLINIC = new Clinic("Synthetic Family Clinic", "General medicine for the whole family",
            "12 Placeholder Lane", "Sample Nagar", "Pune", "Maharashtra", "411001", "+910000000100",
            "frontdesk@synthetic-clinic.example", "Synthetic footer: bring this prescription to your next visit.");
    private static final Doctor DOCTOR = new Doctor("Dr. Test Alpha", "MBBS, MD (Medicine)", "General Physician",
            "SYN-MH-0001");
    private static final PatientInfo PATIENT = new PatientInfo("Asha Synthetic", "P-000001", 36, false, "Female",
            "+910000000111");

    private static Item item(int n) {
        return new Item("Synthetic Medicine " + n, n + "0 mg", "1-0-1", n + " days", "After food, line " + n);
    }

    private static Map<String, String> vitals() {
        Map<String, String> vitals = new LinkedHashMap<>();
        vitals.put("BP", "120/80");
        vitals.put("Pulse", "72");
        vitals.put("Temperature", "98.6 F");
        vitals.put("Weight", "64 kg");
        return vitals;
    }

    private static PrescriptionDocument signed(List<Item> items) {
        return new PrescriptionDocument(CLINIC, DOCTOR, PATIENT, LocalDate.of(2027, 3, 15), false,
                Instant.parse("2027-03-15T05:12:00Z"), vitals(), "Fever and body ache since last night",
                "Viral fever", "Rest and plenty of fluids.\nReturn if the fever lasts beyond 3 days.",
                LocalDate.of(2027, 3, 22), items);
    }

    private record Rendered(int pages, List<String> pageTexts, String allText, List<PDRectangle> pageSizes) {
    }

    private static Rendered render(PrescriptionDocument document) throws IOException {
        byte[] pdf = PrescriptionPdf.render(document, INDIA);
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            List<String> pageTexts = new ArrayList<>();
            List<PDRectangle> sizes = new ArrayList<>();
            for (int page = 1; page <= loaded.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pageTexts.add(normalise(stripper.getText(loaded)));
                sizes.add(loaded.getPage(page - 1).getMediaBox());
            }
            return new Rendered(loaded.getNumberOfPages(), pageTexts, String.join("\n", pageTexts), sizes);
        }
    }

    /** Collapses whitespace so assertions do not depend on where lines happen to wrap. */
    private static String normalise(String text) {
        return text.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    // -- layout ----------------------------------------------------------------

    @Test
    void aTypicalPrescriptionIsOneA4Page() throws IOException {
        Rendered pdf = render(signed(List.of(item(1), item(2), item(3))));

        assertThat(pdf.pages()).isEqualTo(1);
        PDRectangle page = pdf.pageSizes().get(0);
        // A4 is 210 x 297 mm, which is 595.28 x 841.89 points.
        assertThat(page.getWidth()).isBetween(595f, 596f);
        assertThat(page.getHeight()).isBetween(841f, 842.5f);
    }

    @Test
    void carriesTheClinicLetterheadAndTheDoctorsDetails() throws IOException {
        String text = render(signed(List.of(item(1)))).allText();

        assertThat(text)
                .contains("Synthetic Family Clinic")
                .contains("General medicine for the whole family")
                .contains("12 Placeholder Lane, Sample Nagar")
                .contains("Pune, Maharashtra 411001")
                .contains("Phone: +910000000100")
                .contains("frontdesk@synthetic-clinic.example")
                .contains("Dr. Test Alpha")
                .contains("MBBS, MD (Medicine)")
                .contains("General Physician")
                .contains("Reg. No. SYN-MH-0001");
    }

    @Test
    void carriesThePatientLineAndTheClinicalSectionsInReadingOrder() throws IOException {
        String text = render(signed(List.of(item(1)))).allText();

        assertThat(text)
                .contains("Asha Synthetic")
                .contains("36 years / Female")
                .contains("P-000001")
                .contains("15 Mar 2027")
                .contains("BP: 120/80")
                .contains("Weight: 64 kg")
                .contains("Fever and body ache since last night")
                .contains("Viral fever")
                .contains("Rest and plenty of fluids.")
                .contains("Return if the fever lasts beyond 3 days.")
                .contains("22 Mar 2027");
        assertThat(text.indexOf("Synthetic Family Clinic")).isLessThan(text.indexOf("Asha Synthetic"));
        assertThat(text.indexOf("Asha Synthetic")).isLessThan(text.indexOf("DIAGNOSIS"));
        assertThat(text.indexOf("DIAGNOSIS")).isLessThan(text.indexOf("Rx"));
        assertThat(text.indexOf("Synthetic Medicine 1")).isLessThan(text.indexOf("ADVICE"));
        assertThat(text.indexOf("ADVICE")).isLessThan(text.indexOf("Signed electronically"));
    }

    @Test
    void showsWhoSignedAndWhenInIndianTime() throws IOException {
        String text = render(signed(List.of(item(1)))).allText();

        // 05:12 UTC is 10:42 in India.
        assertThat(text).contains("Signed electronically on 15 Mar 2027, 10:42 AM");
        assertThat(text).doesNotContain("DRAFT").doesNotContain("Not signed");
    }

    @Test
    void numbersThePageAndPrintsTheClinicFooter() throws IOException {
        Rendered pdf = render(signed(List.of(item(1))));

        assertThat(pdf.allText()).contains("Page 1 of 1")
                .contains("Synthetic footer: bring this prescription to your next visit.");
    }

    // -- multiple medicines ------------------------------------------------------

    @Test
    void listsEveryMedicineWithDosageFrequencyDurationAndInstructionsInOrder() throws IOException {
        String text = render(signed(List.of(item(1), item(2), item(3), item(4), item(5)))).allText();

        assertThat(text).contains("MEDICINE").contains("DOSAGE").contains("FREQUENCY").contains("DURATION")
                .contains("INSTRUCTIONS");
        int previous = -1;
        for (int n = 1; n <= 5; n++) {
            String row = n + " Synthetic Medicine " + n + " " + n + "0 mg 1-0-1 " + n + " days After food, line " + n;
            int position = text.indexOf(row);
            assertThat(position).as("row for medicine %d", n).isGreaterThan(previous);
            previous = position;
        }
    }

    @Test
    void aLongPrescriptionFlowsOntoMorePagesWithNothingLost() throws IOException {
        List<Item> items = new ArrayList<>();
        for (int n = 1; n <= 60; n++) {
            items.add(item(n));
        }

        Rendered pdf = render(signed(items));

        assertThat(pdf.pages()).isGreaterThanOrEqualTo(2);
        for (int n = 1; n <= 60; n++) {
            assertThat(pdf.allText()).as("medicine %d", n).contains("Synthetic Medicine " + n + " ");
        }
        // The table header repeats, so a later page is readable on its own.
        assertThat(pdf.pageTexts().get(1)).contains("MEDICINE").contains("DOSAGE");
        // Every page is A4, numbered against the total, and carries the footer.
        for (int page = 0; page < pdf.pages(); page++) {
            assertThat(pdf.pageSizes().get(page).getWidth()).isBetween(595f, 596f);
            assertThat(pdf.pageTexts().get(page)).contains("Page " + (page + 1) + " of " + pdf.pages())
                    .contains("Synthetic footer");
        }
        // The signature comes once, at the end.
        assertThat(pdf.pageTexts().get(pdf.pages() - 1)).contains("Signed electronically");
        assertThat(pdf.allText().indexOf("Signed electronically"))
                .isEqualTo(pdf.allText().lastIndexOf("Signed electronically"));
    }

    @Test
    void longTextWrapsInsideThePageInsteadOfBeingCutOff() throws IOException {
        String longInstruction = "Take with a full glass of water ".repeat(12).trim();
        Item wordy = new Item("Synthetic Medicine With A Very Long Descriptive Name For Wrapping", "500 mg",
                "1-1-1", "10 days", longInstruction);

        String text = render(signed(List.of(wordy))).allText();

        assertThat(text).contains("Synthetic Medicine With A Very Long Descriptive Name For Wrapping");
        assertThat(text).contains(longInstruction);
    }

    // -- missing fields ----------------------------------------------------------

    @Test
    void optionalPartsThatAreMissingAreLeftOutCleanly() throws IOException {
        PrescriptionDocument sparse = new PrescriptionDocument(
                new Clinic("Synthetic Family Clinic", null, "12 Placeholder Lane", null, "Pune", "Maharashtra",
                        "411001", "+910000000100", null, null),
                new Doctor("Dr. Test Alpha", null, null, "SYN-MH-0001"),
                new PatientInfo("Asha Synthetic", "P-000001", null, false, "Female", null),
                LocalDate.of(2027, 3, 15), false, Instant.parse("2027-03-15T05:12:00Z"),
                Map.of(), null, "Viral fever", "  ", null, List.of(new Item("Synthetic Medicine 1", null, "", null, null)));

        String text = render(sparse).allText();

        assertThat(text).contains("Synthetic Family Clinic").contains("Viral fever").contains("Synthetic Medicine 1")
                .contains("Reg. No. SYN-MH-0001");
        assertThat(text).doesNotContain("null");
        assertThat(text).doesNotContain("VITALS").doesNotContain("ADVICE").doesNotContain("FOLLOW-UP")
                .doesNotContain("COMPLAINTS");
        // Gender alone, with no dangling separator where the age would be.
        assertThat(text).contains("Female").doesNotContain("/ Female");
    }

    @Test
    void aPrescriptionWithNoMedicinesHasNoEmptyTable() throws IOException {
        String text = render(signed(List.of())).allText();

        assertThat(text).contains("Viral fever").contains("Rest and plenty of fluids.");
        assertThat(text).doesNotContain("Rx").doesNotContain("MEDICINE").doesNotContain("DOSAGE");
    }

    @Test
    void vitalsThatWereNotTakenAreSkipped() throws IOException {
        Map<String, String> partial = new LinkedHashMap<>();
        partial.put("BP", "118/76");
        partial.put("Pulse", " ");
        partial.put("Weight", null);
        PrescriptionDocument document = new PrescriptionDocument(CLINIC, DOCTOR, PATIENT, LocalDate.of(2027, 3, 15),
                false, Instant.parse("2027-03-15T05:12:00Z"), partial, null, "Viral fever", null, null, List.of());

        String text = render(document).allText();

        assertThat(text).contains("BP: 118/76").doesNotContain("Pulse").doesNotContain("Weight");
    }

    @Test
    void anEstimatedAgeSaysSo() throws IOException {
        PrescriptionDocument document = new PrescriptionDocument(CLINIC, DOCTOR,
                new PatientInfo("Ravi Synthetic", "P-000002", 1, true, "Male", null), LocalDate.of(2027, 3, 15),
                false, Instant.parse("2027-03-15T05:12:00Z"), Map.of(), null, "Viral fever", null, null, List.of());

        assertThat(render(document).allText()).contains("About 1 year / Male");
    }

    // -- drafts ------------------------------------------------------------------

    @Test
    void aDraftIsMarkedNotValidOnEveryPageAndCarriesNoSignature() throws IOException {
        List<Item> items = new ArrayList<>();
        for (int n = 1; n <= 60; n++) {
            items.add(item(n));
        }
        PrescriptionDocument draft = new PrescriptionDocument(CLINIC, DOCTOR, PATIENT, LocalDate.of(2027, 3, 15), true,
                null, vitals(), null, "Viral fever", null, null, items);

        Rendered pdf = render(draft);

        assertThat(pdf.pages()).isGreaterThanOrEqualTo(2);
        assertThat(pdf.pageTexts()).allSatisfy(page ->
                assertThat(page).contains("DRAFT - NOT SIGNED - NOT VALID FOR DISPENSING"));
        assertThat(pdf.allText()).contains("Not signed").doesNotContain("Signed electronically");
    }

    // -- text safety -------------------------------------------------------------

    @Test
    void textTypedByThePersonIsPrintedLiterallyNeverAsMarkup() throws IOException {
        PrescriptionDocument document = new PrescriptionDocument(
                new Clinic("Synthetic <Clinic> & Sons", null, "1 \"Quoted\" Road", null, "Pune", "Maharashtra", "411001",
                        "+910000000100", null, "Footer with <b>tags</b> & ampersand"),
                new Doctor("Dr. O'Test", "MBBS", null, "SYN-1"),
                new PatientInfo("Asha <script>alert(1)</script>", "P-000001", 36, false, "Female", null),
                LocalDate.of(2027, 3, 15), false, Instant.parse("2027-03-15T05:12:00Z"), Map.of(),
                "5 < 6 && 7 > 2", "</body></html><h1>Injected</h1>", "Line one\u0000\u0007 control chars removed", null,
                List.of(new Item("Tab <img src=x onerror=alert(1)>", "1 & 1/2", "1-0-1", "3 days", "<i>after</i> food")));

        Rendered pdf = render(document);

        assertThat(pdf.pages()).isEqualTo(1);
        assertThat(pdf.allText())
                .contains("Synthetic <Clinic> & Sons")
                .contains("Dr. O'Test")
                .contains("Asha <script>alert(1)</script>")
                .contains("5 < 6 && 7 > 2")
                .contains("</body></html><h1>Injected</h1>")
                // This one sits in a narrow table column, so it may wrap mid-phrase.
                .containsIgnoringWhitespaces("Tab <img src=x onerror=alert(1)>")
                .contains("<i>after</i> food")
                .contains("Footer with <b>tags</b> & ampersand")
                .contains("Line one control chars removed");
    }

    @Test
    void theHtmlItselfEscapesEveryUserValue() {
        String html = PrescriptionHtml.render(new PrescriptionDocument(CLINIC, DOCTOR,
                new PatientInfo("<b>bold</b>", "P-1", 36, false, "Female", null), LocalDate.of(2027, 3, 15), false,
                Instant.parse("2027-03-15T05:12:00Z"), Map.of("<k>", "<v>"), "a & b", "x < y", null, null,
                List.of(new Item("<m>", "<d>", "<f>", "<u>", "<i>"))), INDIA);

        assertThat(html).contains("&lt;b&gt;bold&lt;/b&gt;").contains("a &amp; b").contains("x &lt; y")
                .contains("&lt;k&gt;").contains("&lt;v&gt;").contains("&lt;m&gt;").contains("&lt;i&gt;");
        assertThat(html).doesNotContain("<b>bold</b>").doesNotContain("<m>");
    }

    @Test
    void theSameSignedPrescriptionAlwaysPrintsTheSameContent() throws IOException {
        PrescriptionDocument document = signed(List.of(item(1), item(2)));

        assertThat(render(document).allText()).isEqualTo(render(document).allText());
    }
}
