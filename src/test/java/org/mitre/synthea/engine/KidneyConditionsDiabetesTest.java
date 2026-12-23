package org.mitre.synthea.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;

import org.junit.Before;
import org.junit.Test;
import org.mitre.synthea.helpers.Utilities;
import org.mitre.synthea.world.agents.Person;
import org.mitre.synthea.world.agents.Provider;
import org.mitre.synthea.world.concepts.HealthRecord.EncounterType;
import org.mitre.synthea.world.concepts.HealthRecord.Entry;
import org.mitre.synthea.world.concepts.VitalSign;
import org.mitre.synthea.world.concepts.healthinsurance.InsurancePlan;
import org.mitre.synthea.world.concepts.healthinsurance.PlanRecord;

public class KidneyConditionsDiabetesTest {
  private static final long TIME = 1577836800000L;
  private static final long LATER = TIME + Utilities.convertTime("years", 1);
  // Disorder of kidney due to diabetes mellitus, and microalbuminuria and proteinuria
  // due to type 2 diabetes mellitus.
  private static final String[] DIABETIC_CODES =
      {"127013003", "90781000119102", "157141000119108"};
  // Microalbuminuria and proteinuria. Nephropathy without diabetes has no code of its own,
  // because the CKD stage or end-stage renal disease is recorded at the same encounter.
  private static final String[] GENERIC_CODES = {"312975006", "29738008"};
  private static final String CKD_STAGE_3 = "433144002";

  private Person person;

  /**
   * A patient at a wellness encounter whose kidney damage has reached proteinuria.
   * chronic_kidney_disease.json sets these attributes for patients with hypertension as well as
   * for patients with diabetes.
   */
  @Before
  public void setup() {
    person = new Person(0L);
    person.attributes.put(Person.BIRTHDATE, 0L);
    InsurancePlan plan = mock(InsurancePlan.class);
    when(plan.getDeductible()).thenReturn(BigDecimal.ZERO);
    person.coverage.getPlanHistory().add(new PlanRecord(TIME, plan, LATER + 1));
    person.setProvider(EncounterType.WELLNESS, mock(Provider.class));

    // The stage 3 diagnosis comes with a metabolic panel, which needs values to report.
    for (VitalSign vitalSign : VitalSign.values()) {
      person.setVitalSign(vitalSign, 1.0);
    }

    person.attributes.put("hypertension", true);
    person.attributes.put("ckd", 3);
    person.attributes.put("nephropathy", true);
    person.attributes.put("microalbuminuria", true);
    person.attributes.put("proteinuria", true);
  }

  private void runKidneyConditions(long time) {
    person.record.encounterStart(time, EncounterType.WELLNESS);
    Module submodule = Module.getModuleByPath("metabolic_syndrome/kidney_conditions");
    assertTrue(submodule.process(person, time));
    // Start from the beginning on the next call, as CallSubmodule does.
    person.attributes.remove(submodule.submoduleName);
  }

  private void assertActive(boolean active, String... codes) {
    for (String code : codes) {
      assertEquals(code, active, person.record.conditionActive(code));
    }
  }

  @Test
  public void withoutDiabetesGetsGenericCodes() {
    runKidneyConditions(TIME);
    assertActive(true, CKD_STAGE_3);
    assertActive(true, GENERIC_CODES);
    assertActive(false, DIABETIC_CODES);
  }

  @Test
  public void withDiabetesGetsDiabeticCodes() {
    person.attributes.put("diabetes", true);
    runKidneyConditions(TIME);
    assertActive(true, DIABETIC_CODES);
    assertActive(false, GENERIC_CODES);
  }

  @Test
  public void laterDiabetesReplacesGenericCodes() {
    runKidneyConditions(TIME);
    assertActive(true, GENERIC_CODES);
    Entry[] generic = Arrays.stream(GENERIC_CODES)
        .map(code -> person.record.present.get(code)).toArray(Entry[]::new);

    person.attributes.put("diabetes", true);
    runKidneyConditions(LATER);
    assertActive(true, DIABETIC_CODES);
    assertActive(false, GENERIC_CODES);
    for (Entry entry : generic) {
      assertEquals(TIME, entry.start);
      assertEquals(LATER, entry.stop);
    }
    for (String code : DIABETIC_CODES) {
      assertEquals(Long.valueOf(LATER), person.record.presentOnset(code));
    }
  }
}
