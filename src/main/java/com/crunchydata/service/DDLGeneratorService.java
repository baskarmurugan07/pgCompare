/*
 * Copyright 2012-2025 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.crunchydata.service;

import com.crunchydata.util.LoggingUtils;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static com.crunchydata.service.DatabaseMetadataService.getQuoteChar;
import static com.crunchydata.util.DataProcessingUtils.ShouldQuoteString;

/**
 * Service for generating CREATE TABLE DDL statements for the target database.
 * Translates source table definitions (from various platforms) to PostgreSQL syntax.
 *
 * @author pgCompare
 */
public class DDLGeneratorService {

    private static final String THREAD_NAME = "ddl-generator";

    /**
     * Generates a CREATE TABLE statement for PostgreSQL from source column metadata.
     *
     * @param props       Application properties
     * @param schemaName  Target schema name
     * @param tableName   Target table name
     * @param columns     Column metadata from ColumnMetadataUtils.getColumns (source)
     * @return CREATE TABLE DDL string, or null if generation fails
     */
    public static String generateCreateTable(Properties props, String schemaName, String tableName, JSONArray columns) {
        try {
            String targetType = props.getProperty("target-type", "postgres");
            String quoteChar = getQuoteChar(targetType);
            boolean schemaPreserveCase = false;
            boolean tablePreserveCase = false;

            StringBuilder sql = new StringBuilder("CREATE TABLE ");
            sql.append(ShouldQuoteString(schemaPreserveCase, schemaName, quoteChar));
            sql.append(".");
            sql.append(ShouldQuoteString(tablePreserveCase, tableName, quoteChar));
            sql.append(" (\n");

            List<String> pkColumns = new ArrayList<>();
            List<String> columnDefs = new ArrayList<>();

            for (int i = 0; i < columns.length(); i++) {
                JSONObject col = columns.getJSONObject(i);
                if (!col.optBoolean("supported", true)) {
                    continue;
                }
                String columnName = col.getString("columnName");
                boolean preserveCase = col.optBoolean("preserveCase", false);
                String pgType = mapToPostgresType(col);
                boolean nullable = col.optBoolean("nullable", true);
                boolean primaryKey = col.optBoolean("primaryKey", false);

                StringBuilder colDef = new StringBuilder("  ");
                colDef.append(ShouldQuoteString(preserveCase, columnName, quoteChar));
                colDef.append(" ").append(pgType);
                if (!nullable) {
                    colDef.append(" NOT NULL");
                }
                columnDefs.add(colDef.toString());

                if (primaryKey) {
                    pkColumns.add(ShouldQuoteString(preserveCase, columnName, quoteChar));
                }
            }

            sql.append(String.join(",\n", columnDefs));
            if (!pkColumns.isEmpty()) {
                sql.append(",\n  PRIMARY KEY (").append(String.join(", ", pkColumns)).append(")");
            }
            sql.append("\n);");

            return sql.toString();
        } catch (Exception e) {
            LoggingUtils.write("severe", THREAD_NAME,
                String.format("Error generating DDL for %s.%s: %s", schemaName, tableName, e.getMessage()));
            return null;
        }
    }

    /**
     * Maps source data type to PostgreSQL type.
     */
    private static String mapToPostgresType(JSONObject col) {
        String dataType = col.optString("dataType", "").toLowerCase().split("\\s|\\(")[0];
        int dataLength = col.optInt("dataLength", 0);
        int precision = col.optInt("dataPrecision", 0);
        int scale = col.optInt("dataScale", 0);

        return switch (dataType) {
            case "int", "integer", "int4", "mediumint", "tinyint", "int2" -> "integer";
            case "bigint", "int8" -> "bigint";
            case "smallint" -> "smallint";
            case "serial", "serial4" -> "serial";
            case "bigserial", "serial8" -> "bigserial";
            case "smallserial", "serial2" -> "smallserial";

            case "decimal", "dec", "numeric", "number", "fixed" -> {
                if (precision > 0) {
                    yield scale > 0 ? String.format("numeric(%d,%d)", precision, scale) : String.format("numeric(%d)", precision);
                }
                yield "numeric";
            }
            case "real", "float4", "float" -> "real";
            case "double", "double precision", "float8", "binary_double", "binary_float" -> "double precision";

            case "varchar", "char", "character varying", "character", "nvarchar", "nvarchar2", "varchar2" -> {
                if (dataLength > 0 && dataLength < 10485760) {
                    yield String.format("character varying(%d)", dataLength);
                }
                yield "text";
            }
            case "text", "clob", "nclob", "ntext", "longtext", "mediumtext" -> "text";
            case "bpchar" -> dataLength > 0 ? String.format("character(%d)", dataLength) : "character(1)";

            case "boolean", "bool", "bit" -> "boolean";

            case "date" -> "date";
            case "time" -> "time";
            case "datetime", "datetime2", "smalldatetime", "timestamp" -> "timestamp";
            case "timestamptz", "timestamp with time zone", "datetimeoffset" -> "timestamp with time zone";
            case "timestamp_ntz", "timestamp_ltz", "year" -> "timestamp";

            case "json", "jsonb" -> "jsonb";
            case "xml" -> "xml";

            case "uuid", "uniqueidentifier" -> "uuid";
            case "money", "smallmoney" -> "numeric(19,4)";

            default -> {
                LoggingUtils.write("warning", THREAD_NAME,
                    String.format("Unknown type '%s' for column - using text", dataType));
                yield "text";
            }
        };
    }
}
