package com.cartati.switching.clearing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.database.JdbcBatchItemWriter;
import org.springframework.batch.item.database.JdbcCursorItemReader;
import org.springframework.batch.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.item.database.builder.JdbcCursorItemReaderBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import com.cartati.switching.config.SwitchProperties;

/**
 * Job Spring Batch de la compensation, lancé une fois par fichier (paramètres : fileId, issuerId, période) :
 * <ol>
 *   <li>{@code clearingExtractStep} (chunk) : lit au curseur, dans le journal, les captures et remboursements de
 *       l'émetteur datés de la période, et les écrit par paquets dans {@code clearing_file_lines} ;</li>
 *   <li>{@code clearingPublishStep} (tasklet) : met les lignes en forme CSV, calcule les totaux de contrôle et
 *       l'empreinte, marque le fichier READY et écrit {@code clearing.file.ready} dans l'outbox, dans une seule
 *       transaction.</li>
 * </ol>
 */
@Configuration
public class ClearingJobConfig {

    public static final String JOB_NAME = "clearingJob";
    static final String FILE_ID = "fileId";
    static final String ISSUER_ID = "issuerId";
    static final String PERIOD_START = "periodStart";
    static final String PERIOD_END = "periodEnd";

    /** Captures et remboursements de la période, numérotés dans l'ordre du fichier (date, puis identifiants). */
    static final String LINES_SQL = """
            SELECT ROW_NUMBER() OVER (ORDER BY l.occurred_at, l.transaction_id, l.refund_id NULLS FIRST) AS line_no, l.*
            FROM (
                SELECT 'CAPTURE' AS line_type, t.transaction_id, NULL::uuid AS refund_id, t.acquirer_id,
                       t.merchant_id, t.masked_pan, t.captured_amount AS amount, t.currency,
                       t.captured_at AS occurred_at, t.authorization_code
                FROM transactions t
                WHERE t.issuer_id = ? AND t.captured_at >= ? AND t.captured_at < ?
                UNION ALL
                SELECT 'REFUND', t.transaction_id, r.refund_id, t.acquirer_id, t.merchant_id, t.masked_pan,
                       r.amount, t.currency, r.refunded_at, t.authorization_code
                FROM refunds r JOIN transactions t ON t.transaction_id = r.transaction_id
                WHERE t.issuer_id = ? AND r.refunded_at >= ? AND r.refunded_at < ?
            ) l
            ORDER BY line_no
            """;

    @Bean
    public Job clearingJob(JobRepository jobs, Step clearingExtractStep, Step clearingPublishStep) {
        return new JobBuilder(JOB_NAME, jobs).start(clearingExtractStep).next(clearingPublishStep).build();
    }

    @Bean
    public Step clearingExtractStep(JobRepository jobs, PlatformTransactionManager transactionManager,
                                    JdbcCursorItemReader<ClearingLine> clearingLineReader,
                                    JdbcBatchItemWriter<ClearingLine> clearingLineWriter,
                                    SwitchProperties properties) {
        return new StepBuilder("clearingExtractStep", jobs)
                .<ClearingLine, ClearingLine>chunk(properties.clearing().chunkSize(), transactionManager)
                .reader(clearingLineReader)
                .writer(clearingLineWriter)
                .build();
    }

    @Bean
    public Step clearingPublishStep(JobRepository jobs, PlatformTransactionManager transactionManager,
                                    ClearingFilePublisher publisher) {
        return new StepBuilder("clearingPublishStep", jobs)
                .tasklet((contribution, context) -> {
                    publisher.publish(UUID.fromString((String) context.getStepContext().getJobParameters()
                            .get(FILE_ID)));
                    return org.springframework.batch.repeat.RepeatStatus.FINISHED;
                }, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    public JdbcCursorItemReader<ClearingLine> clearingLineReader(
            DataSource dataSource,
            @Value("#{jobParameters['" + ISSUER_ID + "']}") String issuerId,
            @Value("#{jobParameters['" + PERIOD_START + "']}") String periodStart,
            @Value("#{jobParameters['" + PERIOD_END + "']}") String periodEnd) {
        OffsetDateTime start = utc(Instant.parse(periodStart));
        OffsetDateTime end = utc(Instant.parse(periodEnd));
        return new JdbcCursorItemReaderBuilder<ClearingLine>()
                .name("clearingLineReader")
                .dataSource(dataSource)
                .sql(LINES_SQL)
                .preparedStatementSetter(ps -> {
                    ps.setString(1, issuerId);
                    ps.setObject(2, start);
                    ps.setObject(3, end);
                    ps.setString(4, issuerId);
                    ps.setObject(5, start);
                    ps.setObject(6, end);
                })
                .rowMapper((rs, i) -> line(rs))
                // Pas de reprise sur un curseur partiel : un job en échec est relancé de zéro (nouveau fichier)
                .saveState(false)
                .build();
    }

    @Bean
    @StepScope
    public JdbcBatchItemWriter<ClearingLine> clearingLineWriter(
            DataSource dataSource, @Value("#{jobParameters['" + FILE_ID + "']}") String fileId) {
        UUID file = UUID.fromString(fileId);
        return new JdbcBatchItemWriterBuilder<ClearingLine>()
                .dataSource(dataSource)
                .sql("INSERT INTO clearing_file_lines (file_id, line_no, line_type, transaction_id, refund_id, "
                        + "acquirer_id, merchant_id, masked_pan, amount, currency, occurred_at, authorization_code) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .itemPreparedStatementSetter((line, ps) -> {
                    ps.setObject(1, file);
                    ps.setInt(2, line.lineNo());
                    ps.setString(3, line.lineType().name());
                    ps.setObject(4, line.transactionId());
                    ps.setObject(5, line.refundId());
                    ps.setString(6, line.acquirerId());
                    ps.setString(7, line.merchantId());
                    ps.setString(8, line.maskedPan());
                    ps.setLong(9, line.amount());
                    ps.setString(10, line.currency());
                    ps.setObject(11, utc(line.occurredAt()));
                    ps.setString(12, line.authorizationCode());
                })
                .build();
    }

    static ClearingLine line(ResultSet rs) throws SQLException {
        return new ClearingLine(rs.getInt("line_no"), ClearingLineType.valueOf(rs.getString("line_type")),
                rs.getObject("transaction_id", UUID.class), rs.getObject("refund_id", UUID.class),
                rs.getString("acquirer_id"), rs.getString("merchant_id"), rs.getString("masked_pan"),
                rs.getLong("amount"), rs.getString("currency"),
                rs.getObject("occurred_at", OffsetDateTime.class).toInstant(), rs.getString("authorization_code"));
    }

    static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
