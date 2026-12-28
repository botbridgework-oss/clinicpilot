package com.clinicpilot.prescription.pdf;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.clinicpilot.prescription.pdf.PrescriptionDocument.Clinic;
import com.clinicpilot.prescription.pdf.PrescriptionDocument.Doctor;
import com.clinicpilot.prescription.pdf.PrescriptionDocument.Item;
import com.clinicpilot.prescription.pdf.PrescriptionDocument.PatientInfo;

/**
 * Lays a prescription out as an A4 page in XHTML and CSS, ready to be turned
 * into a PDF. Every piece of text that came from a person is escaped, so
 * nothing typed into a prescription can change the document's structure.
 *
 * <p>Layout: clinic letterhead with the doctor's details, the patient line,
 * then vitals, complaints, diagnosis, the medicine table, advice and
 * follow-up, and the doctor's signature block. On long prescriptions the
 * table header repeats on each page and every page is numbered.
 */
public final class PrescriptionHtml {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH);

    static final String DRAFT_BANNER = "DRAFT - NOT SIGNED - NOT VALID FOR DISPENSING";

    private static final String CSS = """
            @page {
              size: A4;
              margin: 18mm 15mm 20mm 15mm;
              @top-center { content: element(banner); }
              @bottom-left { content: element(footer); }
              @bottom-right { content: "Page " counter(page) " of " counter(pages); font-family: sans-serif; font-size: 8pt; color: #555555; }
            }
            body { font-family: sans-serif; font-size: 10.5pt; color: #111111; line-height: 1.35; margin: 0; }
            .banner { position: running(banner); text-align: center; font-size: 9pt; font-weight: bold; color: #b42318; letter-spacing: 1px; }
            .footer { position: running(footer); font-size: 8pt; color: #555555; }
            table { border-collapse: collapse; width: 100%; }
            .letterhead td { vertical-align: top; padding: 0; }
            .clinic-name { font-size: 18pt; font-weight: bold; color: #0f766e; }
            .tagline { font-size: 9.5pt; color: #444444; }
            .small { font-size: 9pt; color: #444444; }
            .doctor { text-align: right; }
            .doctor-name { font-size: 12pt; font-weight: bold; }
            .rule { border-top: 1.5pt solid #0f766e; margin: 6pt 0 8pt 0; height: 0; }
            .patient td { padding: 2pt 8pt 2pt 0; vertical-align: top; }
            .label { font-size: 8pt; text-transform: uppercase; color: #555555; letter-spacing: 0.5px; }
            .section { margin-top: 10pt; }
            .section-title { font-size: 9pt; font-weight: bold; text-transform: uppercase; color: #0f766e; letter-spacing: 0.5px; margin-bottom: 2pt; }
            .text { white-space: pre-wrap; }
            .rx { font-size: 16pt; font-weight: bold; margin-top: 12pt; }
            .medicines { -fs-table-paginate: paginate; table-layout: fixed; margin-top: 4pt; }
            .col-medicine { width: 31%; }
            .col-dosage { width: 16%; }
            .col-frequency { width: 14%; }
            .col-duration { width: 12%; }
            .medicines th { text-align: left; font-size: 8.5pt; text-transform: uppercase; color: #444444; border-bottom: 1pt solid #888888; padding: 4pt 6pt 4pt 0; }
            .medicines td { vertical-align: top; border-bottom: 0.5pt solid #cccccc; padding: 5pt 6pt 5pt 0; }
            .medicines tr { page-break-inside: avoid; }
            .medicine-name { font-weight: bold; }
            .num { width: 18pt; color: #555555; }
            .signature { margin-top: 28pt; text-align: right; page-break-inside: avoid; }
            .signature-name { font-weight: bold; margin-top: 2pt; }
            .signed-note { font-size: 8.5pt; color: #444444; }
            """;

    private PrescriptionHtml() {
    }

    /**
     * @param zone the clinic's time zone, for the signing time
     */
    public static String render(PrescriptionDocument doc, ZoneId zone) {
        StringBuilder html = new StringBuilder(8_192);
        html.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en\"><head>")
                .append("<title>Prescription - ").append(esc(doc.patient().patientCode())).append("</title>")
                .append("<style>").append(CSS).append("</style></head><body>");

        // Running elements must come first so they are available on page one.
        if (doc.draft()) {
            html.append("<div class=\"banner\">").append(DRAFT_BANNER).append("</div>");
        }
        html.append("<div class=\"footer\">").append(esc(orEmpty(doc.clinic().footer()))).append("</div>");

        letterhead(html, doc.clinic(), doc.doctor());
        html.append("<div class=\"rule\"></div>");
        patientLine(html, doc);

        if (doc.vitals() != null && doc.vitals().values().stream().anyMatch(PrescriptionHtml::present)) {
            String vitals = doc.vitals().entrySet().stream()
                    .filter(entry -> present(entry.getValue()))
                    .map(entry -> esc(entry.getKey()) + ": " + esc(entry.getValue().trim()))
                    .collect(Collectors.joining(" &#160;&#160; "));
            html.append("<div class=\"section\"><div class=\"section-title\">Vitals</div><div>")
                    .append(vitals).append("</div></div>");
        }
        textSection(html, "Complaints and clinical notes", doc.complaints());
        textSection(html, "Diagnosis", doc.diagnosis());

        if (doc.items() != null && !doc.items().isEmpty()) {
            html.append("<div class=\"rx\">Rx</div>");
            medicines(html, doc.items());
        }

        textSection(html, "Advice", doc.advice());
        if (doc.followUpDate() != null) {
            html.append("<div class=\"section\"><div class=\"section-title\">Follow-up</div><div>")
                    .append(DATE.format(doc.followUpDate())).append("</div></div>");
        }

        signature(html, doc, zone);
        html.append("</body></html>");
        return html.toString();
    }

    private static void letterhead(StringBuilder html, Clinic clinic, Doctor doctor) {
        html.append("<table class=\"letterhead\"><tr><td>")
                .append("<div class=\"clinic-name\">").append(esc(clinic.name())).append("</div>");
        if (present(clinic.tagline())) {
            html.append("<div class=\"tagline\">").append(esc(clinic.tagline().trim())).append("</div>");
        }
        String street = joined(", ", clinic.addressLine1(), clinic.addressLine2());
        String town = joined(" ", joined(", ", clinic.city(), clinic.state()), clinic.pincode());
        for (String line : List.of(street, town, contact(clinic))) {
            if (!line.isEmpty()) {
                html.append("<div class=\"small\">").append(esc(line)).append("</div>");
            }
        }
        html.append("</td><td class=\"doctor\">")
                .append("<div class=\"doctor-name\">").append(esc(doctor.fullName())).append("</div>");
        for (String line : new String[] {doctor.qualification(), doctor.specialization()}) {
            if (present(line)) {
                html.append("<div class=\"small\">").append(esc(line.trim())).append("</div>");
            }
        }
        if (present(doctor.registrationNo())) {
            html.append("<div class=\"small\">Reg. No. ").append(esc(doctor.registrationNo().trim())).append("</div>");
        }
        html.append("</td></tr></table>");
    }

    private static String contact(Clinic clinic) {
        List<String> parts = new ArrayList<>();
        if (present(clinic.phone())) {
            parts.add("Phone: " + clinic.phone().trim());
        }
        if (present(clinic.email())) {
            parts.add(clinic.email().trim());
        }
        return String.join("  |  ", parts);
    }

    private static void patientLine(StringBuilder html, PrescriptionDocument doc) {
        PatientInfo patient = doc.patient();
        List<String> ageAndGender = new ArrayList<>();
        if (patient.ageYears() != null) {
            ageAndGender.add((patient.ageEstimated() ? "About " : "") + patient.ageYears()
                    + (patient.ageYears() == 1 ? " year" : " years"));
        }
        if (present(patient.gender())) {
            ageAndGender.add(patient.gender().trim());
        }
        html.append("<table class=\"patient\"><tr>");
        cell(html, "Patient", patient.fullName());
        cell(html, "Age / Gender", String.join(" / ", ageAndGender));
        cell(html, "Patient No.", patient.patientCode());
        cell(html, "Date", doc.visitDate() == null ? "" : DATE.format(doc.visitDate()));
        html.append("</tr></table>");
    }

    private static void cell(StringBuilder html, String label, String value) {
        html.append("<td><div class=\"label\">").append(label).append("</div><div><b>")
                .append(present(value) ? esc(value.trim()) : "-").append("</b></div></td>");
    }

    private static void textSection(StringBuilder html, String title, String text) {
        if (!present(text)) {
            return;
        }
        html.append("<div class=\"section\"><div class=\"section-title\">").append(title)
                .append("</div><div class=\"text\">").append(esc(text.trim())).append("</div></div>");
    }

    private static void medicines(StringBuilder html, List<Item> items) {
        html.append("<table class=\"medicines\"><thead><tr>")
                .append("<th class=\"num\">#</th><th class=\"col-medicine\">Medicine</th>")
                .append("<th class=\"col-dosage\">Dosage</th><th class=\"col-frequency\">Frequency</th>")
                .append("<th class=\"col-duration\">Duration</th><th>Instructions</th></tr></thead><tbody>");
        int number = 1;
        for (Item item : items) {
            html.append("<tr><td class=\"num\">").append(number++).append("</td>")
                    .append("<td class=\"medicine-name\">").append(esc(orEmpty(item.medicineName()).trim())).append("</td>");
            for (String value : new String[] {item.dosage(), item.frequency(), item.duration(), item.instructions()}) {
                html.append("<td>").append(present(value) ? esc(value.trim()) : "").append("</td>");
            }
            html.append("</tr>");
        }
        html.append("</tbody></table>");
    }

    private static void signature(StringBuilder html, PrescriptionDocument doc, ZoneId zone) {
        Doctor doctor = doc.doctor();
        html.append("<div class=\"signature\">");
        if (doc.draft() || doc.signedAt() == null) {
            html.append("<div class=\"signed-note\">Not signed</div>");
        } else {
            html.append("<div class=\"signed-note\">Signed electronically on ")
                    .append(DATE_TIME.format(doc.signedAt().atZone(zone))).append("</div>");
        }
        html.append("<div class=\"signature-name\">").append(esc(doctor.fullName())).append("</div>");
        String credentials = joined(" | ", doctor.qualification(),
                present(doctor.registrationNo()) ? "Reg. No. " + doctor.registrationNo().trim() : null);
        if (!credentials.isEmpty()) {
            html.append("<div class=\"small\">").append(esc(credentials)).append("</div>");
        }
        html.append("</div>");
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String joined(String separator, String... parts) {
        return Stream.of(parts).filter(PrescriptionHtml::present).map(String::trim)
                .collect(Collectors.joining(separator));
    }

    /** Escapes text for XHTML, and drops control characters that XML does not allow. */
    static String esc(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 16);
        value.codePoints().forEach(c -> {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                case '\n', '\t' -> out.appendCodePoint(c);
                case '\r' -> {
                }
                default -> {
                    boolean allowed = c >= 0x20 && c != 0xFFFE && c != 0xFFFF && !(c >= 0xD800 && c <= 0xDFFF);
                    if (allowed) {
                        out.appendCodePoint(c);
                    }
                }
            }
        });
        return out.toString();
    }
}
