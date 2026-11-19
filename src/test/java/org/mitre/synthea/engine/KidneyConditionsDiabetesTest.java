package org.mitre.synthea.engine;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;

import org.junit.Test;
import org.mitre.synthea.world.agents.Person;
import org.mitre.synthea.world.agents.Provider;
import org.mitre.synthea.world.concepts.HealthRecord.EncounterType;
import org.mitre.synthea.world.concepts.healthinsurance.InsurancePlan;
import org.mitre.synthea.world.concepts.healthinsurance.PlanRecord;

public class KidneyConditionsDiabetesTest {
  private static final long TIME = 1577836800000L;
  // Disorder of kidney due to diabetes mellitus, and microalbuminuria and proteinuria
  // due to type 2 diabetes mellitus.
  private static final String[] DIABETIC_KIDNEY_CODES =
      {"127013003", "90781000119102", "157141000119108"};

  // Run the kidney conditions submodule at a wellness encounter for a patient whose kidney
  // damage has reached proteinuria. chronic_kidney_disease.json sets these attributes for
  // patients with hypertension as well as for patients with diabetes.
  private static Person runKidneyConditions(boolean diabetes) {
    Person person = new Person(0L);
    person.attributes.put(Person.BIRTHDATE, 0L);
    InsurancePlan plan = mock(InsurancePlan.class);
    when(plan.getDeductible()).thenReturn(BigDecimal.ZERO);
    person.coverage.getPlanHistory().add(new PlanRecord(TIME, plan, TIME + 1));
    person.setProvider(EncounterType.WELLNESS, mock(Provider.class));
    person.record.encounterStart(TIME, EncounterType.WELLNESS);

    person.attributes.put("hypertension", true);
    person.attributes.put("nephropathy", true);
    person.attributes.put("microalbuminuria", true);
    person.attributes.put("proteinuria", true);
    if (diabetes) {
      person.attributes.put("diabetes", true);
    }
    Module.getModuleByPath("metabolic_syndrome/kidney_conditions").process(person, TIME);
    return person;
  }

  @Test
  public void hypertensionWithoutDiabetesGetsNoDiabeticKidneyCodes() {
    Person person = runKidneyConditions(false);
    for (String code : DIABETIC_KIDNEY_CODES) {
      assertFalse(code + " without diabetes", person.record.present.containsKey(code));
    }
  }

  @Test
  public void diabetesGetsDiabeticKidneyCodes() {
    Person person = runKidneyConditions(true);
    for (String code : DIABETIC_KIDNEY_CODES) {
      assertTrue(code + " missing with diabetes", person.record.present.containsKey(code));
    }
  }
}
