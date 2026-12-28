package com.clinicpilot.report;

import java.util.List;

import com.clinicpilot.report.ReportCalculator.Day;

/**
 * The daily report as CSV: one row per day of the range. Money columns are
 * included only for someone allowed to see revenue. Amounts are plain numbers
 * with two decimals (no currency sign or thousands separator), so a
 * spreadsheet reads them as numbers.
 */
public final class ReportCsv {

    private ReportCsv() {
    }

    public static String daily(List<Day> days, boolean includeMoney) {
        StringBuilder csv = new StringBuilder();
        csv.append("Date,Appointments,Completed,Cancelled,No-show");
        if (includeMoney) {
            csv.append(",Billed (INR),Collected (INR)");
        }
        csv.append("\r\n");
        for (Day day : days) {
            csv.append(day.date()).append(',')
                    .append(day.appointments()).append(',')
                    .append(day.completed()).append(',')
                    .append(day.cancelled()).append(',')
                    .append(day.noShow());
            if (includeMoney) {
                csv.append(',').append(day.billed().toPlainString())
                        .append(',').append(day.collected().toPlainString());
            }
            csv.append("\r\n");
        }
        return csv.toString();
    }
}
