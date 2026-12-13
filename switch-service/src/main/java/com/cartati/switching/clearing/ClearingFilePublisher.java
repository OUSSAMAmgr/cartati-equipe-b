package com.cartati.switching.clearing;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.kafka.CartatiTopics;
import com.cartati.commons.kafka.OutboxWriter;

/**
 * Dernière étape du job : contenu CSV, totaux de contrôle et empreinte écrits sur le fichier (READY) et
 * {@code clearing.file.ready} mis dans l'outbox, dans la transaction de l'étape (MANDATORY) : un fichier prêt est
 * toujours annoncé, un fichier annoncé est toujours prêt.
 */
@Component
public class ClearingFilePublisher {

    private static final Logger log = LoggerFactory.getLogger(ClearingFilePublisher.class);

    private final ClearingFileRepository files;
    private final JdbcTemplate jdbc;
    private final OutboxWriter outbox;
    private final Clock clock;

    public ClearingFilePublisher(ClearingFileRepository files, JdbcTemplate jdbc, OutboxWriter outbox, Clock clock) {
        this.files = files;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(UUID fileId) {
        ClearingFile file = files.findById(fileId)
                .orElseThrow(() -> new IllegalStateException("Fichier de compensation réservé introuvable : " + fileId));
        List<ClearingLine> lines = jdbc.query("SELECT * FROM clearing_file_lines WHERE file_id = ? ORDER BY line_no",
                (rs, i) -> ClearingJobConfig.line(rs), fileId);
        ClearingTotals totals = ClearingTotals.of(lines);
        Instant generatedAt = clock.instant();
        String content = ClearingCsv.format(file.header(generatedAt), lines, totals);
        String checksum = ClearingCsv.sha256(content);
        file.markReady(totals, content, checksum, generatedAt);
        files.flush();
        outbox.enqueue(CartatiTopics.CLEARING_FILE_READY, ClearingFileReady.of(file));
        log.info("Fichier de compensation {} prêt : {} n°{}, {} ligne(s), net {} centimes", fileId,
                file.getIssuerId(), file.getSequence(), totals.lineCount(), totals.netAmount());
    }
}
