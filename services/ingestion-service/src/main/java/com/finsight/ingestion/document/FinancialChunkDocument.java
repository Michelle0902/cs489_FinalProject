package com.finsight.ingestion.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.Mapping;

@Document(indexName = "financial_chunks", createIndex = true)
@Mapping(mappingPath = "/financial_chunks-mapping.json")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FinancialChunkDocument {
    @Id
    private String id;
    @Field(type = FieldType.Keyword)
    private String documentId;
    @Field(type = FieldType.Keyword)
    private String company;
    @Field(type = FieldType.Integer)
    private Integer year;
    @Field(type = FieldType.Keyword)
    private String reportType;
    @Field(type = FieldType.Integer)
    private Integer chunkIndex;
    @Field(type = FieldType.Text)
    private String content;
    @Field(type = FieldType.Dense_Vector, dims = 1536)
    private float[] embedding;
}
