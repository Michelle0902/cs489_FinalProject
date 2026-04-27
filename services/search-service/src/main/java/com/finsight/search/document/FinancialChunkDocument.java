package com.finsight.search.document;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

@Document(indexName = "financial_chunks", createIndex = false)
@Getter
@Setter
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
