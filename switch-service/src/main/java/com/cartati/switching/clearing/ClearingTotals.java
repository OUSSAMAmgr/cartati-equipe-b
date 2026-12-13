package com.cartati.switching.clearing;

import java.util.List;

/** Totaux de contrôle (ligne {@code T}) : nombres et sommes en centimes, calculés sur les lignes du fichier. */
public record ClearingTotals(int lineCount, int captureCount, long captureTotal, int refundCount, long refundTotal) {

    public static ClearingTotals of(List<ClearingLine> lines) {
        int captures = 0;
        int refunds = 0;
        long captureSum = 0;
        long refundSum = 0;
        for (ClearingLine line : lines) {
            if (line.lineType() == ClearingLineType.CAPTURE) {
                captures++;
                captureSum = Math.addExact(captureSum, line.amount());
            } else {
                refunds++;
                refundSum = Math.addExact(refundSum, line.amount());
            }
        }
        return new ClearingTotals(lines.size(), captures, captureSum, refunds, refundSum);
    }

    /** Solde : captures − remboursements ; négatif si l'émetteur est créditeur. */
    public long netAmount() {
        return Math.subtractExact(captureTotal, refundTotal);
    }
}
