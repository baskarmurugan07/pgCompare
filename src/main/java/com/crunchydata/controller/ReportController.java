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

package com.crunchydata.controller;

import com.crunchydata.config.ApplicationContext;
import com.crunchydata.util.DisplayOperations;
import com.crunchydata.util.LoggingUtils;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.FileWriter;
import java.io.IOException;
import java.text.DecimalFormat;
import java.util.List;

import static com.crunchydata.util.HTMLWriterUtils.*;

/**
 * Controller class that provides a simplified interface for report operations.
 * This class has been refactored to use specialized services for better separation
 * of concerns and improved maintainability.
 *
 * @author Brian Pace
 */
public class ReportController {

    private static final String THREAD_NAME = "report-ctrl";
    
    // Constants for summary generation
    private static final int DEFAULT_INDENT = 0;
    private static final DecimalFormat NUMBER_FORMATTER = new DecimalFormat("###,###,###,###,###");
    private static final int MIN_ELAPSED_TIME_SECONDS = 1;

    /**
     * Generate HTML report from report data.
     *
     * @param report Report content as JSON array
     * @param filePath HTML file name and location
     * @param title Report title
     */
    public static void generateHtmlReport(JSONArray report, String filePath, String title) {
        LoggingUtils.write("info", THREAD_NAME, String.format("Generating HTML report: %s", filePath));

        try (FileWriter writer = new FileWriter(filePath)) {
            writeHtmlHeader(writer, title);
            writeHtmlContent(writer, report);
            writeHtmlFooter(writer);

            LoggingUtils.write("info", THREAD_NAME, "HTML report generated successfully");

        } catch (IOException e) {
            LoggingUtils.write("severe", THREAD_NAME,
                    String.format("Error generating HTML report: %s", e.getMessage()));
            throw new RuntimeException("Failed to generate HTML report", e);
        }
    }

    /**
     * Generate an HTML report for DDL check (tables missing in target).
     *
     * @param filePath     HTML file path
     * @param missingTables List of missing table info (schemaName, tableName)
     * @param ddlText      Generated CREATE TABLE statements
     */
    public static void appendDDLToReport(String filePath, List<JSONObject> missingTables, String ddlText) {
        LoggingUtils.write("info", THREAD_NAME, String.format("Generating DDL report: %s", filePath));

        try (FileWriter writer = new FileWriter(filePath)) {
            writeHtmlHeader(writer, "pgCompare - DDL Check (Tables Missing in Target)");

            writer.write("<h2>Tables Missing in Target</h2>");
            writer.write("<p>These tables exist in source but not in target. Generated CREATE TABLE statements below.</p>");
            writer.write("<table><tr><th>Schema</th><th>Table</th></tr>");
            for (JSONObject t : missingTables) {
                writer.write(String.format("<tr><td>%s</td><td>%s</td></tr>",
                    escapeHtml(t.optString("schemaName", "")),
                    escapeHtml(t.optString("tableName", ""))));
            }
            writer.write("</table>");

            writer.write("<h2>Generated DDL</h2>");
            writer.write("<pre style='background:#f5f5f5;padding:1em;overflow:auto;'>");
            writer.write(escapeHtml(ddlText));
            writer.write("</pre>");

            writeHtmlFooter(writer);
            LoggingUtils.write("info", THREAD_NAME, "DDL report generated successfully");
        } catch (IOException e) {
            LoggingUtils.write("severe", THREAD_NAME,
                String.format("Error generating DDL report: %s", e.getMessage()));
        }
    }

    /**
     * Generate a SQL file for DDL check (tables missing in target).
     *
     * @param filePath     SQL file path
     * @param missingTables List of missing table info (schemaName, tableName)
     * @param ddlText      Generated CREATE TABLE statements
     */
    public static void generateDDLSQLReport(String filePath, List<JSONObject> missingTables, String ddlText) {
        LoggingUtils.write("info", THREAD_NAME, String.format("Generating DDL SQL report: %s", filePath));

        try (FileWriter writer = new FileWriter(filePath)) {
            writer.write("-- pgCompare DDL Report\n");
            writer.write("-- Generated: " + new java.util.Date() + "\n");
            writer.write("-- \n");
            writer.write("-- Tables Missing in Target\n");
            writer.write("-- " + "=".repeat(70) + "\n");
            
            for (JSONObject t : missingTables) {
                writer.write(String.format("-- Schema: %s, Table: %s\n",
                    t.optString("schemaName", ""),
                    t.optString("tableName", "")));
            }
            
            writer.write("-- " + "=".repeat(70) + "\n\n");
            writer.write(ddlText);

            LoggingUtils.write("info", THREAD_NAME, "DDL SQL report generated successfully");
        } catch (IOException e) {
            LoggingUtils.write("severe", THREAD_NAME,
                String.format("Error generating DDL SQL report: %s", e.getMessage()));
        }
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /**
     * Generate complete report with job summary and table results.
     *
     * @param context Application context
     * @param tablesProcessed Number of tables processed
     * @param runResult JSON array containing results for each table
     * @param stats Summary statistics
     * @param isCheck Whether this was a recheck operation
     */
    public static void generateCompleteReport(ApplicationContext context, int tablesProcessed,
                                              JSONArray runResult, SummaryStatistics stats, boolean isCheck) {

        // Create job summary JSON
        JSONObject jobSummary = createJobSummaryData(tablesProcessed, stats);

        // Create report layouts
        JSONArray jobSummaryLayout = createJobSummaryLayout();
        JSONArray runResultLayout = createRunResultLayout();

        // Build report array
        JSONArray reportArray = new JSONArray()
                .put(createSection("Job Summary", new JSONArray().put(jobSummary), jobSummaryLayout))
                .put(createSection("Table Summary", runResult, runResultLayout));

        // Add check results if this was a recheck operation
        if (isCheck) {
            addCheckResultsToReport(reportArray, runResult);
            
            // Add fix SQL results if fix mode is enabled
            if ("true".equals(com.crunchydata.config.Settings.Props.getProperty("fix"))) {
                addFixSQLToReport(reportArray, runResult);
            }
        }

        generateHtmlReport(reportArray, context.getReportFileName(), "pgCompare Summary");
    }

    /**
     * Create and display summary of the comparison operation using optimized services.
     * 
     * @param context Application context
     * @param tablesProcessed Number of tables processed
     * @param runResult JSON array containing results for each table
     * @param isCheck Whether this was a recheck operation
     */
    public static void createSummary(ApplicationContext context, int tablesProcessed, JSONArray runResult, boolean isCheck) {
        try {
            DisplayOperations.printSummary("Summary: ", DEFAULT_INDENT);

            if (tablesProcessed > 0) {
                SummaryStatistics stats = calculateSummaryStatistics(runResult, context.getStartStopWatch());
                DisplayOperations.displayTableSummaries(runResult);
                DisplayOperations.displayJobSummary(tablesProcessed, stats);
                
                // Display fix SQL if fix mode is enabled
                if (isCheck && "true".equals(com.crunchydata.config.Settings.Props.getProperty("fix"))) {
                    displayFixSQLSummary(runResult);
                }
                
                if (context.isGenReport()) {
                    // Check if report filename ends with .sql
                    if (context.getReportFileName().toLowerCase().endsWith(".sql")) {
                        generateSQLReport(context.getReportFileName(), runResult, isCheck);
                    } else {
                        generateCompleteReport(context, tablesProcessed, runResult, stats, isCheck);
                    }
                }
            } else {
                DisplayOperations.displayNoTablesMessage(isCheck);
            }
        } catch (Exception e) {
            LoggingUtils.write("severe", THREAD_NAME,
                String.format("Error creating summary: %s", e.getMessage()));
            throw new RuntimeException("Failed to create summary", e);
        }
    }

    /**
     * Calculate summary statistics from the run results.
     *
     * @param runResult JSON array containing results for each table
     * @param startStopWatch Start time of the operation
     * @return SummaryStatistics object containing calculated statistics
     */
    public static SummaryStatistics calculateSummaryStatistics(JSONArray runResult, long startStopWatch) {
        long totalRows = 0;
        long outOfSyncRows = 0;
        long elapsedTime = Math.max((System.currentTimeMillis() - startStopWatch) / 1000, MIN_ELAPSED_TIME_SECONDS);

        for (int i = 0; i < runResult.length(); i++) {
            JSONObject tableResult = runResult.getJSONObject(i);

            if (tableResult.has("totalRows")) {
                totalRows += tableResult.getLong("totalRows");
            }

            if (tableResult.has("notEqual") || tableResult.has("missingSource") || tableResult.has("missingTarget")) {
                long notEqual = tableResult.optLong("notEqual", 0);
                long missingSource = tableResult.optLong("missingSource", 0);
                long missingTarget = tableResult.optLong("missingTarget", 0);
                outOfSyncRows += notEqual + missingSource + missingTarget;
            }
        }

        LoggingUtils.write("info", THREAD_NAME,
                String.format("Summary calculated: %d total rows, %d out of sync rows, %d seconds elapsed",
                        totalRows, outOfSyncRows, elapsedTime));

        return new SummaryStatistics(totalRows, outOfSyncRows, elapsedTime);
    }

    /**
     * Create a report section with title, data, and layout.
     *
     * @param title Section title
     * @param data Report data
     * @param layout Layout settings
     * @return JSON Object containing the section
     */
    public static JSONObject createSection(String title, Object data, JSONArray layout) {
        return new JSONObject()
                .put("title", title)
                .put("data", data)
                .put("layout", layout);
    }

    /**
     * Create job summary layout for the report.
     *
     * @return JSONArray containing column definitions
     */
    public static JSONArray createJobSummaryLayout() {
        return new JSONArray(List.of(
                createReportColumn("Tables Processed", "tablesProcessed", "right-align", false),
                createReportColumn("Elapsed Time", "elapsedTime", "right-align", false),
                createReportColumn("Rows per Second", "rowsPerSecond", "right-align", false),
                createReportColumn("Total Rows", "totalRows", "right-align", false),
                createReportColumn("Out of Sync Rows", "outOfSyncRows", "right-align", false)
        ));
    }

    /**
     * Create run result layout for the report.
     *
     * @return JSONArray containing column definitions
     */
    public static JSONArray createRunResultLayout() {
        return new JSONArray(List.of(
                createReportColumn("Table", "tableName", "left-align", false),
                createReportColumn("Compare Status", "compareStatus", "left-align", false),
                createReportColumn("Elapsed Time", "elapsedTime", "right-align", true),
                createReportColumn("Rows per Second", "rowsPerSecond", "right-align", true),
                createReportColumn("Rows Total", "totalRows", "right-align", true),
                createReportColumn("Rows Equal", "equal", "right-align", true),
                createReportColumn("Rows Not Equal", "notEqual", "right-align", true),
                createReportColumn("Rows Missing on Source", "missingSource", "right-align", true),
                createReportColumn("Rows Missing on Target", "missingTarget", "right-align", true)
        ));
    }

    /**
     * Create check result layout for recheck operations.
     *
     * @return JSONArray containing column definitions
     */
    public static JSONArray createCheckResultLayout() {
        return new JSONArray(List.of(
                createReportColumn("Primary Key", "pk", "left-align", false),
                createReportColumn("Status", "compareStatus", "left-align", false),
                createReportColumn("Result", "compareResult", "left-align", false)
        ));
    }

    /**
     * Create job summary data object.
     *
     * @param tablesProcessed Number of tables processed
     * @param stats Summary statistics
     * @return Job summary JSON object
     */
    private static JSONObject createJobSummaryData(int tablesProcessed, SummaryStatistics stats) {
        return new JSONObject()
                .put("tablesProcessed", NUMBER_FORMATTER.format(tablesProcessed))
                .put("elapsedTime", NUMBER_FORMATTER.format(stats.elapsedTime()))
                .put("totalRows", NUMBER_FORMATTER.format(stats.totalRows()))
                .put("outOfSyncRows", NUMBER_FORMATTER.format(stats.outOfSyncRows()))
                .put("rowsPerSecond", NUMBER_FORMATTER.format(stats.getThroughput()));
    }

    /**
     * Add check results to the report if this was a recheck operation.
     *
     * @param reportArray The report array to add results to
     * @param runResult JSON array containing results for each table
     */
    private static void addCheckResultsToReport(JSONArray reportArray, JSONArray runResult) {
        JSONArray checkResultLayout = createCheckResultLayout();

        for (int i = 0; i < runResult.length(); i++) {
            JSONObject tableResult = runResult.getJSONObject(i);
            if (tableResult.has("checkResult")) {
                String tableName = tableResult.getString("tableName");
                JSONArray checkData = tableResult.getJSONObject("checkResult").getJSONArray("data");
                reportArray.put(createSection(String.format("Table: %s", tableName), checkData, checkResultLayout));
            }
        }
    }

    /**
     * Create a report column definition.
     *
     * @param header Column header text
     * @param key JSON key for the column data
     * @param align CSS alignment class
     * @param commaFormat Whether to apply comma formatting
     * @return JSONObject containing column definition
     */
    public static JSONObject createReportColumn(String header, String key, String align, boolean commaFormat) {
        return new JSONObject()
                .put("columnHeader", header)
                .put("columnClass", align)
                .put("columnKey", key)
                .put("commaFormat", commaFormat);
    }

    /**
     * Display fix SQL summary to console.
     *
     * @param runResult JSON array containing results for each table
     */
    private static void displayFixSQLSummary(JSONArray runResult) {
        int totalFixSQL = 0;
        
        DisplayOperations.printSummary("", 0);
        DisplayOperations.printSummary("Fix SQL Statements:", 0);
        DisplayOperations.printSummary("===================", 0);
        
        for (int i = 0; i < runResult.length(); i++) {
            JSONObject tableResult = runResult.getJSONObject(i);
            if (tableResult.has("checkResult")) {
                JSONObject checkResult = tableResult.getJSONObject("checkResult");
                if (checkResult.has("fixSQL")) {
                    String tableName = tableResult.getString("tableName");
                    JSONArray fixSQLArray = checkResult.getJSONArray("fixSQL");
                    int count = checkResult.optInt("fixSQLCount", 0);
                    
                    if (count > 0) {
                        DisplayOperations.printSummary("", 0);
                        DisplayOperations.printSummary(String.format("Table: %s (%d statements)", 
                                                                    tableName, count), 2);
                        
                        for (int j = 0; j < fixSQLArray.length(); j++) {
                            JSONObject fixEntry = fixSQLArray.getJSONObject(j);
                            DisplayOperations.printSummary(String.format("PK: %s", fixEntry.getString("pk")), 4);
                            DisplayOperations.printSummary(fixEntry.getString("sql"), 6);
                            DisplayOperations.printSummary("", 0);
                        }
                        
                        totalFixSQL += count;
                    }
                }
            }
        }
        
        if (totalFixSQL > 0) {
            DisplayOperations.printSummary("", 0);
            DisplayOperations.printSummary(String.format("Total Fix SQL Statements: %d", totalFixSQL), 2);
            DisplayOperations.printSummary("===================", 0);
        } else {
            DisplayOperations.printSummary("No fix SQL statements generated.", 2);
        }
    }

    /**
     * Add fix SQL statements to the HTML report.
     *
     * @param reportArray The report array to add results to
     * @param runResult JSON array containing results for each table
     */
    private static void addFixSQLToReport(JSONArray reportArray, JSONArray runResult) {
        JSONArray fixSQLLayout = createFixSQLLayout();
        
        for (int i = 0; i < runResult.length(); i++) {
            JSONObject tableResult = runResult.getJSONObject(i);
            if (tableResult.has("checkResult")) {
                JSONObject checkResult = tableResult.getJSONObject("checkResult");
                if (checkResult.has("fixSQL")) {
                    String tableName = tableResult.getString("tableName");
                    JSONArray fixSQLData = checkResult.getJSONArray("fixSQL");
                    int count = checkResult.optInt("fixSQLCount", 0);
                    
                    if (count > 0) {
                        reportArray.put(createSection(
                            String.format("Fix SQL for Table: %s (%d statements)", tableName, count), 
                            fixSQLData, 
                            fixSQLLayout));
                    }
                }
            }
        }
    }

    /**
     * Create fix SQL layout for the report.
     *
     * @return JSONArray containing column definitions
     */
    public static JSONArray createFixSQLLayout() {
        return new JSONArray(List.of(
                createReportColumn("Primary Key", "pk", "left-align", false),
                createReportColumn("SQL Statement", "sql", "left-align", false)
        ));
    }

    /**
     * Generate SQL file containing only SQL fix statements.
     *
     * @param filePath SQL file path
     * @param runResult JSON array containing results for each table
     * @param isCheck Whether this was a recheck operation
     */
    public static void generateSQLReport(String filePath, JSONArray runResult, boolean isCheck) {
        LoggingUtils.write("info", THREAD_NAME, String.format("Generating SQL report: %s", filePath));

        try (FileWriter writer = new FileWriter(filePath)) {
            // Write header comment
            writer.write("-- pgCompare SQL Fix Statements\n");
            writer.write("-- Generated: " + new java.util.Date() + "\n");
            writer.write("-- \n");

            if (!isCheck) {
                // This is a compare operation, not a check operation
                writer.write("-- NOTE: SQL fix statements are only generated during 'check' operations.\n");
                writer.write("-- \n");
                writer.write("-- To generate SQL fix statements:\n");
                writer.write("--   1. First run: java -jar pgcompare.jar compare --batch 0\n");
                writer.write("--   2. Then run:  java -jar pgcompare.jar check --batch 0 --report " + new java.io.File(filePath).getName() + "\n");
                writer.write("-- \n");
                writer.write("-- The check operation will re-validate out-of-sync rows and generate\n");
                writer.write("-- INSERT, UPDATE, and DELETE statements to synchronize the databases.\n");
                writer.write("-- \n");
                
                // Write summary of discrepancies found
                writer.write("-- \n");
                writer.write("-- Comparison Summary:\n");
                writer.write("-- " + "=".repeat(70) + "\n");
                
                for (int i = 0; i < runResult.length(); i++) {
                    JSONObject tableResult = runResult.getJSONObject(i);
                    String tableName = tableResult.getString("tableName");
                    int notEqual = tableResult.optInt("notEqual", 0);
                    int missingSource = tableResult.optInt("missingSource", 0);
                    int missingTarget = tableResult.optInt("missingTarget", 0);
                    int totalDiscrepancies = notEqual + missingSource + missingTarget;
                    
                    if (totalDiscrepancies > 0) {
                        writer.write(String.format("-- Table: %s\n", tableName));
                        writer.write(String.format("--   Not Equal: %d\n", notEqual));
                        writer.write(String.format("--   Missing Source: %d\n", missingSource));
                        writer.write(String.format("--   Missing Target: %d\n", missingTarget));
                        writer.write(String.format("--   Total Discrepancies: %d\n", totalDiscrepancies));
                        writer.write("-- \n");
                    }
                }
                
                LoggingUtils.write("info", THREAD_NAME, 
                    "SQL report created with instructions. Run 'check' operation to generate fix statements.");
                return;
            }

            // This is a check operation - generate actual SQL fix statements
            if (!"true".equals(com.crunchydata.config.Settings.Props.getProperty("fix"))) {
                writer.write("-- WARNING: Fix mode is not enabled.\n");
                writer.write("-- \n");
                writer.write("-- To enable SQL fix generation, add 'fix = true' to pgcompare.properties\n");
                writer.write("-- or set environment variable PGCOMPARE_FIX=true\n");
                writer.write("-- \n");
                LoggingUtils.write("warning", THREAD_NAME, 
                    "SQL report generation requires fix mode enabled. Set fix=true in properties.");
                return;
            }

            writer.write("-- WARNING: Review these statements carefully before execution\n");
            writer.write("-- \n\n");

            int totalStatements = 0;

            // Process each table's results
            for (int i = 0; i < runResult.length(); i++) {
                JSONObject tableResult = runResult.getJSONObject(i);
                
                if (tableResult.has("checkResult")) {
                    JSONObject checkResult = tableResult.getJSONObject("checkResult");
                    
                    if (checkResult.has("fixSQL")) {
                        String tableName = tableResult.getString("tableName");
                        JSONArray fixSQLArray = checkResult.getJSONArray("fixSQL");
                        int count = checkResult.optInt("fixSQLCount", 0);

                        if (count > 0) {
                            // Write table section header
                            writer.write("-- " + "=".repeat(70) + "\n");
                            writer.write(String.format("-- Table: %s (%d statements)\n", tableName, count));
                            writer.write("-- " + "=".repeat(70) + "\n\n");

                            // Write each SQL statement
                            for (int j = 0; j < fixSQLArray.length(); j++) {
                                JSONObject fixEntry = fixSQLArray.getJSONObject(j);
                                String pk = fixEntry.getString("pk");
                                String sql = fixEntry.getString("sql");

                                writer.write(String.format("-- Primary Key: %s\n", pk));
                                writer.write(sql);
                                writer.write("\n\n");
                            }

                            totalStatements += count;
                        }
                    }
                }
            }

            // Write footer
            writer.write("-- " + "=".repeat(70) + "\n");
            writer.write(String.format("-- Total SQL Statements: %d\n", totalStatements));
            writer.write("-- " + "=".repeat(70) + "\n");

            LoggingUtils.write("info", THREAD_NAME, 
                String.format("SQL report generated successfully with %d statements", totalStatements));

        } catch (IOException e) {
            LoggingUtils.write("severe", THREAD_NAME,
                    String.format("Error generating SQL report: %s", e.getMessage()));
            throw new RuntimeException("Failed to generate SQL report", e);
        }
    }

    /**
     * Inner class to hold summary statistics.
     */
    public record SummaryStatistics(long totalRows, long outOfSyncRows, long elapsedTime) {
        public long getThroughput() {
            return elapsedTime > 0 ? totalRows / elapsedTime : totalRows;
        }
    }

}