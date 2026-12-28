package org.mitre.synthea.export;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpression;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import org.apache.commons.io.IOUtils;
import org.junit.BeforeClass;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mitre.synthea.FailedExportHelper;
import org.mitre.synthea.ParallelTestingService;
import org.mitre.synthea.TestHelper;
import org.mitre.synthea.engine.Generator;
import org.mitre.synthea.helpers.Config;
import org.mitre.synthea.world.agents.PayerManager;
import org.mitre.synthea.world.agents.Person;
import org.mitre.synthea.world.concepts.HealthRecord.Code;
import org.mitre.synthea.world.concepts.HealthRecord.Encounter;
import org.mitre.synthea.world.concepts.HealthRecord.Observation;
import org.mitre.synthea.world.concepts.HealthRecord.Report;
import org.mitre.synthea.world.concepts.healthinsurance.PlanRecord;
import org.mitre.synthea.world.geography.Location;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * This is a rudimentary check of the CCDA Export. It uses XPath expressions to ensure that the
 * mandatory sections for the Continuity of Care Document (CCD) (V3) are present as specified in
 * HL7 Implementation Guide for CDA® Release 2: Consolidated CDA Templates for Clinical Notes
 * Specification Version: 2.1.0.7 September 2022.
 */
public class CCDAExporterTest {

  @Rule
  public TemporaryFolder tempFolder = new TemporaryFolder();

  public static HashMap<String, XPathExpression> sectionExpressions = new HashMap<>();

  /**
   * Creates XPath expressions to find each mandatory section in the CCDA / CCD document.
   * @throws XPathExpressionException should never happen
   */
  @BeforeClass
  public static void loadXPathExpressions() throws XPathExpressionException {
    XPathFactory xpathFactory = XPathFactory.newInstance();
    XPath xpath = xpathFactory.newXPath();
    XPathExpression allergiesSection = xpath.compile("/ClinicalDocument/component/structuredBody"
            + "/component/section/templateId[@root=\"2.16.840.1.113883.10.20.22.2.6.1\"]");
    sectionExpressions.put("Allergies and Intolerances Section", allergiesSection);
    XPathExpression medicationSection = xpath.compile("/ClinicalDocument/component/structuredBody"
            + "/component/section/templateId[@root=\"2.16.840.1.113883.10.20.22.2.1.1\"]");
    sectionExpressions.put("Medications Section", medicationSection);
    XPathExpression problemSection = xpath.compile("/ClinicalDocument/component/structuredBody"
            + "/component/section/templateId[@root=\"2.16.840.1.113883.10.20.22.2.5.1\"]");
    sectionExpressions.put("Problem Section", problemSection);
    XPathExpression resultsSection = xpath.compile("/ClinicalDocument/component/structuredBody"
            + "/component/section/templateId[@root=\"2.16.840.1.113883.10.20.22.2.3.1\" "
            + "and @extension=\"2015-08-01\"]");
    sectionExpressions.put("Results Section", resultsSection);
    XPathExpression socialHistorySection = xpath.compile("/ClinicalDocument/component"
            + "/structuredBody/component/section"
            + "/templateId[@root=\"2.16.840.1.113883.10.20.22.2.17\" "
            + "and @extension=\"2015-08-01\"]");
    sectionExpressions.put("Social History Section", socialHistorySection);
    XPathExpression vitalSignsSection = xpath.compile("/ClinicalDocument/component/structuredBody"
            + "/component/section/templateId[@root=\"2.16.840.1.113883.10.20.22.2.4.1\"]");
    sectionExpressions.put("Vital Signs Section", vitalSignsSection);
    XPathExpression vitalSignsOrganizerInterval = xpath.compile(
        "/ClinicalDocument/component/structuredBody/component/section"
        + "/templateId[@root=\"2.16.840.1.113883.10.20.22.2.4.1\"]"
        + "/../entry/organizer/templateId[@root=\"2.16.840.1.113883.10.20.22.4.26\"]"
        + "/../effectiveTime/low/../high");
    sectionExpressions.put("Vital Signs Organizer Interval", vitalSignsOrganizerInterval);
  }

  @Test
  public void testCCDAExport() throws Exception {
    PayerManager.clear();
    PayerManager.loadPayers(new Location(Generator.DEFAULT_STATE, null));
    TestHelper.loadTestProperties();
    Generator.DEFAULT_STATE = Config.get("test_state.default", "Massachusetts");
    Config.set("exporter.baseDirectory", tempFolder.newFolder().toString());
    List<String> errors = ParallelTestingService.runInParallel((person) -> {
      List<String> validationErrors = new ArrayList<String>();
      TestHelper.exportOff();
      Config.set("exporter.ccda.export", "true");
      String ccdaXml = CCDAExporter.export(person, System.currentTimeMillis());
      InputStream inputStream = IOUtils.toInputStream(ccdaXml, "UTF-8");
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      DocumentBuilder builder = factory.newDocumentBuilder();
      Document doc = builder.parse(inputStream);
      sectionExpressions.forEach((section, expression) -> {
        try {
          NodeList nodeList = (NodeList) expression.evaluate(doc, XPathConstants.NODESET);
          if (nodeList.getLength() == 0) {
            validationErrors.add("Unable to find the " + section);
          }
          if (nodeList.getLength() > 1) {
            validationErrors.add("More than one " + section);
          }
        } catch (XPathExpressionException xpe) {
          validationErrors.add("Issue trying to find the " + section + "\n" + xpe.getMessage());
        }
      });
      return validationErrors;
    });

    assertEquals("Validation of exported CCDA failed: "
        + String.join("|", errors), 0, errors.size());
  }

  @Test
  public void testExportWithNoPreferredWellnessProvider() throws Exception {
    PayerManager.clear();
    PayerManager.loadPayers(new Location(Generator.DEFAULT_STATE, null));
    TestHelper.loadTestProperties();
    Person[] people = TestHelper.getGeneratedPeople();
    List<String> validationErrors = new ArrayList<String>();
    TestHelper.exportOff();
    Config.set("exporter.ccda.export", "true");
    Optional<Person> personWithWellnessProvider = Arrays.stream(people).filter((person -> {
      return person.attributes.get(Person.PREFERREDYPROVIDER + "wellness") != null;
    })).findFirst();
    if (personWithWellnessProvider.isPresent()) {
      Person toExport = personWithWellnessProvider.get();
      toExport.attributes.remove(Person.PREFERREDYPROVIDER + "wellness");
      String ccdaXml = CCDAExporter.export(toExport, System.currentTimeMillis());
      InputStream inputStream = IOUtils.toInputStream(ccdaXml, "UTF-8");
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      DocumentBuilder builder = factory.newDocumentBuilder();
      Document doc = builder.parse(inputStream);
      sectionExpressions.forEach((section, expression) -> {
        try {
          NodeList nodeList = (NodeList) expression.evaluate(doc, XPathConstants.NODESET);
          if (nodeList.getLength() == 0) {
            validationErrors.add("Unable to find the " + section);
          }
          if (nodeList.getLength() > 1) {
            validationErrors.add("More than one " + section);
          }
        } catch (XPathExpressionException xpe) {
          validationErrors.add("Issue trying to find the " + section + "\n" + xpe.getMessage());
        }
      });
      assertEquals(0, validationErrors.size());
    } else {
      System.out.println("There were no people generated that have wellness providers... odd.");
    }
  }

  @Test
  public void testExportDoesNotCreateMaxValueCoverageStopTime() throws Exception {
    PayerManager.clear();
    PayerManager.loadPayers(new Location(Generator.DEFAULT_STATE, null));
    TestHelper.loadTestProperties();
    Person toExport = TestHelper.getGeneratedPeople()[0];
    long exportTime = System.currentTimeMillis();
    toExport.coverage.getLastPlanRecord().updateStopTime(exportTime - 1);

    CCDAExporter.export(toExport, exportTime);

    assertFalse(toExport.coverage.getPlanHistory().stream()
        .anyMatch(planRecord -> planRecord.getStopTime() == Long.MAX_VALUE));
  }

  @Test
  public void testEthnicGroupCodeUsesEthnicityAttribute() throws Exception {
    PayerManager.clear();
    PayerManager.loadPayers(new Location(Generator.DEFAULT_STATE, null));
    TestHelper.loadTestProperties();
    TestHelper.exportOff();
    Config.set("exporter.ccda.export", "true");
    XPathExpression ethnicGroupCode = XPathFactory.newInstance().newXPath().compile(
        "/ClinicalDocument/recordTarget/patientRole/patient/ethnicGroupCode/@code");
    Person[] people = TestHelper.getGeneratedPeople();

    Person hispanic = people[0];
    hispanic.attributes.put(Person.ETHNICITY, "hispanic");
    Document doc = parse(CCDAExporter.export(hispanic, System.currentTimeMillis()));
    assertEquals("2135-2", ethnicGroupCode.evaluate(doc));

    Person nonHispanic = people[1];
    nonHispanic.attributes.put(Person.ETHNICITY, "nonhispanic");
    doc = parse(CCDAExporter.export(nonHispanic, System.currentTimeMillis()));
    assertEquals("2186-5", ethnicGroupCode.evaluate(doc));
  }

  @Test
  public void testResultValuesAreExported() throws Exception {
    PayerManager.clear();
    PayerManager.loadPayers(new Location(Generator.DEFAULT_STATE, null));
    TestHelper.loadTestProperties();
    TestHelper.exportOff();
    Config.set("exporter.ccda.export", "true");
    Person person = TestHelper.getGeneratedPeople()[0];
    Encounter encounter = person.record.encounters.get(0);
    long time = encounter.start;

    Observation coded = person.record.new Observation(time, "5778-6",
        new Code("SNOMED-CT", "371254008", "Brown color (qualifier value)"));
    coded.codes.add(new Code("LOINC", "5778-6", "Color of Urine"));
    Observation text = person.record.new Observation(time, "630-4",
        "Greater than 100,000 colony forming units per volume of specimen");
    text.codes.add(new Code("LOINC", "630-4", "Bacteria identified in Urine by Culture"));
    Report report = person.record.new Report(time, "24356-8", List.of(coded, text));
    report.codes.add(new Code("LOINC", "24356-8", "Urinalysis complete panel - Urine"));
    encounter.reports.add(report);

    Document doc = parse(CCDAExporter.export(person, System.currentTimeMillis()));
    XPath xpath = XPathFactory.newInstance().newXPath();
    String codedValue = "//observation[id/@root=\"" + coded.uuid + "\"]/value";
    assertEquals("CD", xpath.evaluate(codedValue + "/@*[name()=\"xsi:type\"]", doc));
    assertEquals("371254008", xpath.evaluate(codedValue + "/@code", doc));
    assertEquals("2.16.840.1.113883.6.96", xpath.evaluate(codedValue + "/@codeSystem", doc));
    String textValue = "//observation[id/@root=\"" + text.uuid + "\"]/value";
    assertEquals("ST", xpath.evaluate(textValue + "/@*[name()=\"xsi:type\"]", doc));
    assertEquals(text.value, xpath.evaluate(textValue, doc));
  }

  private static Document parse(String xml) throws Exception {
    DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
    return builder.parse(IOUtils.toInputStream(xml, "UTF-8"));
  }
  
  public void testExportAfterTheLastPlanLeavesCoverageUnchanged() throws Exception {
    PayerManager.clear();
    PayerManager.loadPayers(new Location(Generator.DEFAULT_STATE, null));
    TestHelper.loadTestProperties();
    Person toExport = TestHelper.getGeneratedPeople()[0];
    PlanRecord lastPlan = toExport.coverage.getLastPlanRecord();
    long lastPlanStop = lastPlan.getStopTime();
    int plans = toExport.coverage.getPlanHistory().size();

    // A plan stops just before its stop time, so the person has none at that time
    CCDAExporter.export(toExport, lastPlanStop);

    assertEquals(plans, toExport.coverage.getPlanHistory().size());
    assertEquals(lastPlanStop, lastPlan.getStopTime());
  }

  @Ignore("Manual test to debug failed CCDA exports.")
  @Test
  public void testFailedCCDAExports() throws Exception {
    System.out.println("Revalidating Failed CCDA Exports...");
    TestHelper.loadTestProperties();
    List<String> validationErrors = new ArrayList<String>();
    List<File> failures = FailedExportHelper.loadFailures("CCDA");
    for (File failure : failures) {
      System.out.println("Validating " + failure.getAbsolutePath() + "...");
      validationErrors.clear();
      String content = new String(Files.readAllBytes(failure.toPath()));
      InputStream inputStream = IOUtils.toInputStream(content, "UTF-8");
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      DocumentBuilder builder = factory.newDocumentBuilder();
      Document doc = builder.parse(inputStream);
      sectionExpressions.forEach((section, expression) -> {
        try {
          NodeList nodeList = (NodeList) expression.evaluate(doc, XPathConstants.NODESET);
          if (nodeList.getLength() == 0) {
            validationErrors.add("Unable to find the " + section);
          }
          if (nodeList.getLength() > 1) {
            validationErrors.add("More than one " + section);
          }
        } catch (XPathExpressionException xpe) {
          validationErrors.add("Issue trying to find the " + section + "\n" + xpe.getMessage());
        }
      });
      if (validationErrors.isEmpty()) {
        System.out.println("  No validation errors.");
      } else {
        System.out.println("Validation Errors: " + validationErrors.size());
      }
    }
    System.out.println("Done.");
  }

}
