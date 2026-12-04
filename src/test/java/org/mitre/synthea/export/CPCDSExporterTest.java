package org.mitre.synthea.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mitre.synthea.TestHelper;
import org.mitre.synthea.engine.Generator;
import org.mitre.synthea.helpers.Config;
import org.mitre.synthea.helpers.SimpleCSV;

public class CPCDSExporterTest {
  /**
   * Temporary folder for any exported files, guaranteed to be deleted at the end of the test.
   */
  @Rule
  public TemporaryFolder tempFolder = new TemporaryFolder();

  @Test
  public void testCPCDSExport() throws Exception {
    TestHelper.exportOff();
    TestHelper.loadTestProperties();
    Generator.DEFAULT_STATE = Config.get("test_state.default", "Massachusetts");
    Config.set("exporter.cpcds.export", "true");
    Config.set("exporter.csv.folder_per_run", "false");
    File tempOutputFolder = tempFolder.newFolder();
    Config.set("exporter.baseDirectory", tempOutputFolder.toString());


    int numberOfPeople = 10;
    Generator generator = new Generator(numberOfPeople, 42L, 42L);
    generator.options.overflow = false;
    for (int i = 0; i < numberOfPeople; i++) {
      generator.generatePerson(i);
    }
    // Adding post completion exports to generate organizations and providers CSV files
    Exporter.runPostCompletionExports(generator);

    // if we get here we at least had no exceptions

    File expectedExportFolder = tempOutputFolder.toPath().resolve("cpcds").toFile();

    assertTrue(expectedExportFolder.exists() && expectedExportFolder.isDirectory());

    int count = 0;
    for (File csvFile : expectedExportFolder.listFiles()) {
      if (!csvFile.getName().endsWith(".csv")) {
        continue;
      }

      String csvData = new String(Files.readAllBytes(csvFile.toPath()));

      // the CPCDS exporter doesn't use the SimpleCSV class to write the data,
      // so we can use it here for a level of validation
      List<LinkedHashMap<String, String>> rows = SimpleCSV.parse(csvData);
      assertTrue(SimpleCSV.isValid(csvData));
      if (csvFile.getName().equals("CPCDS_Claims.csv")) {
        checkDeductibles(rows);
      }

      count++;
    }

    assertEquals("Expected 5 CSV files in the output directory, found " + count, 5, count);
  }

  /**
   * The deductible of each line is the deductible the patient paid toward that line, and the
   * deductible of each claim is the sum of the deductibles of its lines.
   */
  private void checkDeductibles(List<LinkedHashMap<String, String>> rows) {
    assertTrue("No claims were exported", rows.size() > 0);
    Map<String, BigDecimal> claimDeductibles = new HashMap<String, BigDecimal>();
    Map<String, BigDecimal> lineDeductibleTotals = new HashMap<String, BigDecimal>();
    for (Map<String, String> row : rows) {
      String claimId = row.get("Claim unique identifier");
      BigDecimal claimDeductible = new BigDecimal(row.get("Member paid deductible"));
      BigDecimal lineDeductible = new BigDecimal(row.get("Line patient deductible"));
      BigDecimal claimTotal = new BigDecimal(row.get("Claim total submitted amount"));
      BigDecimal lineTotal = new BigDecimal(row.get("Line submitted amount"));
      assertTrue(claimId, claimDeductible.compareTo(claimTotal) <= 0);
      assertTrue(claimId, lineDeductible.compareTo(lineTotal) <= 0);
      BigDecimal previous = claimDeductibles.put(claimId, claimDeductible);
      if (previous != null) {
        // every line of a claim repeats the claim's deductible
        assertEquals(claimId, 0, previous.compareTo(claimDeductible));
      }
      lineDeductibleTotals.merge(claimId, lineDeductible, BigDecimal::add);
    }
    int claimsWithDeductible = 0;
    for (String claimId : claimDeductibles.keySet()) {
      BigDecimal claimDeductible = claimDeductibles.get(claimId);
      assertEquals(claimId, 0, claimDeductible.compareTo(lineDeductibleTotals.get(claimId)));
      if (claimDeductible.signum() > 0) {
        claimsWithDeductible++;
      }
    }
    assertTrue("No claim had a deductible", claimsWithDeductible > 0);
  }
}
