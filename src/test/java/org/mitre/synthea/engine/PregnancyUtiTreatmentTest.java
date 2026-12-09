package org.mitre.synthea.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;
import org.mitre.synthea.world.agents.Person;
import org.mitre.synthea.world.concepts.HealthRecord;
import org.powermock.reflect.Whitebox;

/**
 * Pregnancy antibiotic rules from ACOG Clinical Consensus No. 4 (2023).
 */
public class PregnancyUtiTreatmentTest {
  private static final String NITRO = "Nitro 7 day generic";

  @Test
  public void fosfomycinIsASingle3gDose() {
    State fosfo = module().getState("Fosfo");
    HealthRecord.Code code = firstCode(fosfo);
    assertEquals("808917", code.code);
    assertEquals("RxNorm", code.system);
    assertTrue(code.display.contains("3000 MG"));
    assertTrue(code.display.contains("Granules"));

    JsonObject prescription = Whitebox.getInternalState(fosfo, "prescription");
    JsonObject dosage = prescription.getAsJsonObject("dosage");
    JsonObject duration = prescription.getAsJsonObject("duration");
    assertEquals(1, dosage.get("amount").getAsInt());
    assertEquals(1, dosage.get("frequency").getAsInt());
    assertEquals(1, duration.get("quantity").getAsInt());
    assertEquals("days", duration.get("unit").getAsString());

    assertEquals(7, durationDays(module().getState("Cepha 7 day")));
    assertEquals(7, durationDays(module().getState("AmxClav 875, 7 day")));
    assertEquals(7, durationDays(module().getState("Cefpo 100")));
  }

  @Test
  public void nitrofurantoinAllowedInSecondAndThirdTrimesterBefore38Weeks() {
    Set<String> second = cystitisTargets(pregnant(2, null));
    Set<String> third = cystitisTargets(pregnant(3, null));
    assertEquals(second, third);
    assertTrue(second.contains(NITRO));
    assertTrue(third.contains(NITRO));
  }

  @Test
  public void nitrofurantoinBlockedInFirstTrimesterAndAt38Weeks() {
    assertFalse(cystitisTargets(pregnant(1, null)).contains(NITRO));
    assertFalse(cystitisTargets(pregnant(3, true)).contains(NITRO));
    assertFalse(cystitisTargets(pregnant(2, true)).contains(NITRO));

    Person ckd = pregnant(3, null);
    ckd.attributes.put("ckd", 4);
    assertFalse(cystitisTargets(ckd).contains(NITRO));
  }

  @Test
  public void pyelonephritisIvPlusOralIs14Days() {
    Module antibiotics = module();
    int intravenous = durationDays(antibiotics.getState("Ceftriaxone"));
    int cephalexin = durationDays(antibiotics.getState("Cepha 13 day"));
    int amoxClav = durationDays(antibiotics.getState("AmxClav 875, 13 day"));
    int cefpodoxime = durationDays(antibiotics.getState("Cefpo 200, 13 day"));
    assertEquals(1, intravenous);
    assertEquals(13, cephalexin);
    assertEquals(13, amoxClav);
    assertEquals(13, cefpodoxime);
    assertEquals(14, intravenous + cephalexin);
    assertEquals(14, intravenous + amoxClav);
    assertEquals(14, intravenous + cefpodoxime);

    Set<String> oral = pyeloTargets(pregnant(3, null));
    assertEquals(Set.of("Cepha 13 day", "AmxClav 875, 13 day", "Cefpo 200, 13 day"), oral);
    assertFalse(oral.contains(NITRO));
    assertFalse(oral.contains("Fosfo"));

    Person allergic = pregnant(3, null);
    allergic.record.present.put("7984", allergic.record.new Entry(0L, "7984"));
    assertEquals(Set.of("Cefpo 200, 13 day"), pyeloTargets(allergic));
  }

  private static Module module() {
    Module antibiotics = Module.getModuleByPath("uti/abx_tx");
    assertNotNull(antibiotics);
    return antibiotics;
  }

  private static Person pregnant(int trimester, Boolean nearTerm) {
    Person person = new Person(1L);
    person.attributes.put("pregnant", true);
    person.attributes.put("pregnancy_trimester", trimester);
    if (nearTerm != null) {
      person.attributes.put("pregnancy_near_term", nearTerm);
    }
    return person;
  }

  private static Set<String> cystitisTargets(Person person) {
    return matchedTargets(module().getState("Pregnant Female with Cystitis"), person);
  }

  private static Set<String> pyeloTargets(Person person) {
    return matchedTargets(module().getState("Pregnant Female with Pyelo"), person);
  }

  private static Set<String> matchedTargets(State state, Person person) {
    List<?> options = Whitebox.getInternalState(state.getTransition(), "transitions");
    for (Object option : options) {
      Logic condition = Whitebox.getInternalState(option, "condition");
      if (condition == null || condition.test(person, 0L)) {
        return targets(option);
      }
    }
    throw new AssertionError("no transition matched");
  }

  private static Set<String> targets(Object option) {
    String direct = Whitebox.getInternalState(option, "transition");
    if (direct != null) {
      return Set.of(direct);
    }
    List<?> distributions = Whitebox.getInternalState(option, "distributions");
    Set<String> names = new LinkedHashSet<String>();
    for (Object distribution : distributions) {
      names.add(Whitebox.getInternalState(distribution, "transition"));
    }
    return names;
  }

  private static int durationDays(State state) {
    JsonObject prescription = Whitebox.getInternalState(state, "prescription");
    return prescription.getAsJsonObject("duration").get("quantity").getAsInt();
  }

  private static HealthRecord.Code firstCode(State state) {
    List<HealthRecord.Code> codes = Whitebox.getInternalState(state, "codes");
    return codes.get(0);
  }
}
