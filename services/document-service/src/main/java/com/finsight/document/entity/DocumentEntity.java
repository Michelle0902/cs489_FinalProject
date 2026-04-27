package com.finsight.document.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "documents")
@Getter
@Setter
public class DocumentEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private String fileName;
    private String storagePath;
    private String company;
    @Column(name = "report_year")
    private Integer year;
    private String reportType;
    private String status;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String summary;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String keyMetricsJson;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String keywordsJson;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String suggestedQuestionsJson;

    @Lob
    @Column(columnDefinition = "CLOB")
    private String dashboardSpecJson;

    private Instant createdAt;
}