package org.mitre.synthea.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import com.google.gson.JsonObject;

import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;
import org.mitre.synthea.helpers.Config;
import org.mitre.synthea.helpers.Utilities;
import org.mitre.synthea.world.agents.PayerManager;
import org.mitre.synthea.world.agents.Person;
import org.mitre.synthea.world.agents.Provider;
import org.mitre.synthea.world.concepts.HealthRecord;
import org.mitre.synthea.world.concepts.HealthRecord.Code;
import org.mitre.synthea.world.concepts.HealthRecord.EncounterType;
import org.mitre.synthea.world.concepts.HealthRecord.Medication;
import org.mitre.synthea.world.concepts.HealthRecord.ReactionSeverity;
import org.mitre.synthea.world.concepts.VitalSign;
import org.mitre.synthea.world.geography.Location;

public class SinusitisAntibioticTest {
  private static final long TIME = 1577836800000L;
  private static final long DAY = Utilities.convertTime("days", 1);

  private static final String BACTERIAL = "75498004";
  private static final String VIRAL = "444814009";
  private static final String INFLAMMATION = "36971009";

  private static final String ANAPHYLAXIS = "39579001";
  private static final String ANGIOEDEMA = "402387002";
  private static final String WHEAL = "247472004";
  private static final String DYSPNEA = "267036007";
  private static final String RASH = "271807003";

  private static final String AMOXCLAV_TABLET = "562251";
  private static final String AMOXCLAV_SUSPENSION = "617430";
  private static final String CLINDAMYCIN_SOLUTION = "562266";
  private static final String CLINDAMYCIN_CAPSULE = "284215";
  private static final String CEFPODOXIME_SUSPENSION = "309077";
  private static final String CEFPODOXIME_TABLET = "309078";
  private static final String LEVOFLOXACIN_SOLUTION = "477391";
  private static final String LEVOFLOXACIN_TABLET = "199885";
  private static final String DOXYCYCLINE = "1649987";

  private static Module sinusitis;

  /**
   * Load the production sinusitis module.
   * @throws Exception if the module cannot be loaded
   */
  @BeforeClass
  public static void loadModule() throws Exception {
    PayerManager.loadPayers(new Location(
        Config.get("test_state.default", "Massachusetts"), null));
    sinusitis = Module.loadFile(Paths.get("modules", "sinusitis.json"), false, null, false);
  }

  private static Person patient(long seed, int ageInMonths, double weight, String condition,
      String... reactions) {
    long birth = Instant.ofEpochMilli(TIME).atZone(ZoneOffset.UTC)
        .minusMonths(ageInMonths).toInstant().toEpochMilli();
    Person person = new Person(seed);
    person.attributes.put(Person.BIRTHDATE, birth);
    person.attributes.put(Person.GENDER, "F");
    person.coverage.setPlanToNoInsurance(birth);
    person.coverage.setPlanToNoInsurance(TIME + Utilities.convertTime("years", 1));
    person.setProvider(EncounterType.WELLNESS, mock(Provider.class));
    person.setProvider(EncounterType.AMBULATORY, mock(Provider.class));
    person.setVitalSign(VitalSign.WEIGHT, weight);

    person.record.encounterStart(TIME, EncounterType.AMBULATORY);
    person.reserveCurrentEncounter(TIME, sinusitis.name);
    HealthRecord.Entry onset = person.record.conditionStart(TIME, condition);
    onset.codes.add(new Code("SNOMED-CT", condition, condition));
    person.attributes.put("Sinusitis Condition", onset);
    if (reactions != null) {
      HealthRecord.Allergy allergy = person.record.allergyStart(TIME, "7984");
      allergy.reactions = new HashMap<>();
      for (String reaction : reactions) {
        allergy.reactions.put(new Code("SNOMED-CT", reaction, reaction),
            ANAPHYLAXIS.equals(reaction) ? ReactionSeverity.SEVERE : ReactionSeverity.MILD);
      }
    }
    return person;
  }

  private static Person notAllergic(int ageInMonths, double weight, String condition) {
    return patient(0L, ageInMonths, weight, condition, (String[]) null);
  }

  private static Person allergic(int ageInMonths, double weight, String condition,
      String... reactions) {
    return patient(0L, ageInMonths, weight, condition, reactions);
  }

  private static String currentState(Person person) {
    return person.history.get(0).name;
  }

  private static List<Medication> chooseAntibiotic(Person person) {
    LinkedList<State> history = new LinkedList<>();
    history.add(sinusitis.getState("Antibiotic_Age_Check").clone());
    history.add(sinusitis.getState("Doctor_Visit").clone());
    person.attributes.put(sinusitis.name, history);
    sinusitis.process(person, TIME);
    return person.record.encounters.get(0).medications;
  }

  private static void assertOrder(Medication medication, String code, int days, boolean dosed) {
    assertEquals(code, medication.codes.get(0).code);
    JsonObject duration = medication.prescriptionDetails.getAsJsonObject("duration");
    assertEquals(days, duration.get("quantity").getAsInt());
    assertEquals("days", duration.get("unit").getAsString());
    assertEquals(dosed, medication.prescriptionDetails.has("dosage"));
    if (dosed) {
      JsonObject dosage = medication.prescriptionDetails.getAsJsonObject("dosage");
      assertEquals(1, dosage.get("amount").getAsInt());
      assertEquals(2, dosage.get("frequency").getAsInt());
      assertEquals(1, dosage.get("period").getAsInt());
      assertEquals("days", dosage.get("unit").getAsString());
      assertEquals(2 * days, medication.getQuantity());
    }
  }

  private static void assertNoAntibiotic(Person person) {
    assertTrue(chooseAntibiotic(person).isEmpty());
    assertEquals("Wait_for_condition_to_resolve", currentState(person));
  }

  private static void assertCourse(Person person, String condition, int days, String... codes) {
    List<Medication> medications = chooseAntibiotic(person);
    assertEquals(codes.length, medications.size());
    for (int i = 0; i < codes.length; i++) {
      boolean dosed = CEFPODOXIME_TABLET.equals(codes[i]) || DOXYCYCLINE.equals(codes[i]);
      assertOrder(medications.get(i), codes[i], days, dosed);
    }

    sinusitis.process(person, TIME + days * DAY - 1);
    for (String code : codes) {
      assertTrue(person.record.medicationActive(code));
    }

    sinusitis.process(person, TIME + days * DAY + 3 * DAY);
    for (Medication medication : medications) {
      assertEquals(TIME + days * DAY, medication.stop);
      assertFalse(person.record.present.containsKey(medication.type));
    }
    boolean active = person.record.present.containsKey(condition);
    if (INFLAMMATION.equals(condition)) {
      assertTrue(active);
      assertEquals("Chronic_Sinusitis_Continues", currentState(person));
    } else if (active) {
      assertEquals(BACTERIAL, condition);
      assertEquals("Wait_for_condition_to_resolve", currentState(person));
    } else {
      assertEquals("Potential_Onset", currentState(person));
    }
  }

  private static List<HealthRecord.Encounter> runUntilResolved(Person person, String start) {
    LinkedList<State> history = new LinkedList<>();
    history.add(sinusitis.getState(start).clone());
    history.add(sinusitis.getState("Doctor_Visit").clone());
    person.attributes.put(sinusitis.name, history);
    long time = TIME;
    sinusitis.process(person, time);
    while (person.record.present.containsKey(BACTERIAL)) {
      time += 7 * DAY;
      assertTrue(time < TIME + Utilities.convertTime("years", 1));
      sinusitis.process(person, time);
      assertFalse(person.hadPriorState("Chronic_Sinusitis_Continues"));
    }
    List<HealthRecord.Encounter> encounters = person.record.encounters;
    for (HealthRecord.Encounter followUp : encounters.subList(1, encounters.size())) {
      assertEquals("390906007", followUp.codes.get(0).code);
      assertEquals(BACTERIAL, followUp.reason.code);
    }
    return encounters;
  }

  @Test
  public void infantsUnderSixMonthsGetNoAntibiotic() {
    for (String condition : new String[] {BACTERIAL, VIRAL, INFLAMMATION}) {
      assertNoAntibiotic(notAllergic(5, 7.0, condition));
      assertNoAntibiotic(allergic(5, 7.0, condition, RASH));
      assertNoAntibiotic(allergic(5, 7.0, condition, WHEAL));
      assertNoAntibiotic(allergic(5, 7.0, condition, ANAPHYLAXIS));
    }
  }

  @Test
  public void youngChildrenWithNonTypeOneAllergyGetCombinationLiquids() {
    for (int months : new int[] {6, 36, 107}) {
      assertCourse(allergic(months, 20.0, BACTERIAL, RASH), BACTERIAL, 10,
          CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
    }
    assertCourse(allergic(36, 14.0, BACTERIAL), BACTERIAL, 10,
        CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
  }

  @Test
  public void youngChildrenWithAnaphylaxisGetLevofloxacinOnlyForBacterialSinusitis() {
    for (int months : new int[] {6, 36, 107}) {
      assertCourse(allergic(months, 20.0, BACTERIAL, ANAPHYLAXIS), BACTERIAL, 10,
          LEVOFLOXACIN_SOLUTION);
      assertNoAntibiotic(allergic(months, 20.0, VIRAL, ANAPHYLAXIS));
      assertNoAntibiotic(allergic(months, 20.0, INFLAMMATION, ANAPHYLAXIS));
    }
  }

  @Test
  public void childrenWithHivesGetLevofloxacinOnlyForBacterialSinusitis() {
    for (int months : new int[] {6, 36, 107, 108, 143}) {
      assertCourse(allergic(months, 20.0, BACTERIAL, WHEAL), BACTERIAL, 10,
          LEVOFLOXACIN_SOLUTION);
      assertNoAntibiotic(allergic(months, 20.0, VIRAL, WHEAL));
      assertNoAntibiotic(allergic(months, 20.0, INFLAMMATION, WHEAL));
    }
    for (int months : new int[] {144, 215}) {
      assertCourse(allergic(months, 50.0, BACTERIAL, WHEAL), BACTERIAL, 10,
          LEVOFLOXACIN_TABLET);
      assertNoAntibiotic(allergic(months, 50.0, VIRAL, WHEAL));
      assertNoAntibiotic(allergic(months, 50.0, INFLAMMATION, WHEAL));
    }
    assertCourse(allergic(60, 18.0, BACTERIAL, WHEAL, RASH), BACTERIAL, 10,
        LEVOFLOXACIN_SOLUTION);
    assertCourse(allergic(60, 18.0, BACTERIAL, WHEAL, DYSPNEA), BACTERIAL, 10,
        LEVOFLOXACIN_SOLUTION);
  }

  @Test
  public void angioedemaIsImmediateOnlyWithHivesOrDyspnea() {
    assertCourse(allergic(60, 18.0, BACTERIAL, ANGIOEDEMA, WHEAL), BACTERIAL, 10,
        LEVOFLOXACIN_SOLUTION);
    assertCourse(allergic(60, 18.0, BACTERIAL, ANGIOEDEMA, DYSPNEA), BACTERIAL, 10,
        LEVOFLOXACIN_SOLUTION);
    assertNoAntibiotic(allergic(60, 18.0, VIRAL, ANGIOEDEMA, DYSPNEA));
    assertCourse(allergic(60, 18.0, BACTERIAL, ANGIOEDEMA), BACTERIAL, 10,
        CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
    assertCourse(allergic(60, 18.0, BACTERIAL, ANGIOEDEMA, RASH), BACTERIAL, 10,
        CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
    assertCourse(allergic(60, 18.0, BACTERIAL, DYSPNEA), BACTERIAL, 10,
        CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
  }

  @Test
  public void adolescentsWithNonTypeOneAllergyGetTheSameCombination() {
    for (int months : new int[] {108, 143}) {
      assertCourse(allergic(months, 35.0, BACTERIAL, RASH), BACTERIAL, 10,
          CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
    }
    for (int months : new int[] {144, 215}) {
      assertCourse(allergic(months, 50.0, BACTERIAL, RASH), BACTERIAL, 10,
          CLINDAMYCIN_CAPSULE, CEFPODOXIME_TABLET);
    }
  }

  @Test
  public void adolescentsWithAnaphylaxisGetLevofloxacinOnlyForBacterialSinusitis() {
    for (int months : new int[] {108, 143}) {
      assertCourse(allergic(months, 35.0, BACTERIAL, ANAPHYLAXIS), BACTERIAL, 10,
          LEVOFLOXACIN_SOLUTION);
    }
    for (int months : new int[] {144, 215}) {
      assertCourse(allergic(months, 50.0, BACTERIAL, ANAPHYLAXIS), BACTERIAL, 10,
          LEVOFLOXACIN_TABLET);
      assertNoAntibiotic(allergic(months, 50.0, VIRAL, ANAPHYLAXIS));
    }
  }

  @Test
  public void adultsWithPenicillinAllergyGetDoxycyclineForSevenDays() {
    for (int months : new int[] {216, 480, 900}) {
      for (String reaction : new String[] {RASH, WHEAL, ANGIOEDEMA, ANAPHYLAXIS}) {
        assertCourse(allergic(months, 70.0, BACTERIAL, reaction), BACTERIAL, 7, DOXYCYCLINE);
      }
    }
  }

  @Test
  public void patientsWithoutPenicillinAllergyGetAmoxicillinClavulanate() {
    assertCourse(notAllergic(6, 8.0, BACTERIAL), BACTERIAL, 10, AMOXCLAV_SUSPENSION);
    assertCourse(notAllergic(36, 14.0, BACTERIAL), BACTERIAL, 10, AMOXCLAV_SUSPENSION);
    assertCourse(notAllergic(156, 39.9, BACTERIAL), BACTERIAL, 10, AMOXCLAV_SUSPENSION);
    assertCourse(notAllergic(156, 40.0, BACTERIAL), BACTERIAL, 10, AMOXCLAV_TABLET);
    assertCourse(notAllergic(215, 60.0, BACTERIAL), BACTERIAL, 10, AMOXCLAV_TABLET);
    assertCourse(notAllergic(216, 60.0, BACTERIAL), BACTERIAL, 7, AMOXCLAV_TABLET);
  }

  @Test
  public void treatedOutcomeDependsOnInfectionType() {
    assertCourse(notAllergic(480, 70.0, VIRAL), VIRAL, 7, AMOXCLAV_TABLET);
    assertCourse(notAllergic(480, 70.0, INFLAMMATION), INFLAMMATION, 7, AMOXCLAV_TABLET);
    assertCourse(allergic(36, 14.0, INFLAMMATION, RASH), INFLAMMATION, 10,
        CLINDAMYCIN_SOLUTION, CEFPODOXIME_SUSPENSION);
  }

  @Test
  public void untreatedOutcomeDependsOnInfectionTypeNotOnlyOnTreatment() {
    State wait = sinusitis.getState("Wait_for_condition_to_resolve");
    assertEquals("Sinusitis_Ends", wait.transition(notAllergic(480, 70.0, VIRAL), TIME));
    assertEquals("Observed_Bacterial_Outcome",
        wait.transition(notAllergic(480, 70.0, BACTERIAL), TIME));
    assertEquals("Chronic_Sinusitis_Continues",
        wait.transition(notAllergic(480, 70.0, INFLAMMATION), TIME));
  }

  @Test
  public void bacterialSinusitisResolvesAtThePublishedRates() {
    for (int months : new int[] {36, 215}) {
      assertEquals(0.785, resolutionRate("Treated_Outcome", months), 0.02);
      assertEquals(0.597, resolutionRate("Observed_Bacterial_Outcome", months), 0.02);
    }
    for (int months : new int[] {216, 600}) {
      assertEquals(0.729, resolutionRate("Treated_Outcome", months), 0.02);
      assertEquals(0.65, resolutionRate("Observed_Bacterial_Outcome", months), 0.02);
    }
  }

  private static double resolutionRate(String outcome, int ageInMonths) {
    State state = sinusitis.getState(outcome);
    Person person = notAllergic(ageInMonths, 50.0, BACTERIAL);
    int total = 10000;
    int resolved = 0;
    for (int i = 0; i < total; i++) {
      String next = state.transition(person, TIME);
      if ("Sinusitis_Ends".equals(next)) {
        resolved++;
      } else {
        assertEquals("Infection_Follow_Up", next);
      }
    }
    return (double) resolved / total;
  }

  private static void assertFailedCourseIsNotRepeated(int ageInMonths, double weight, int orders,
      String... reactions) {
    int total = 100;
    int failed = 0;
    for (long seed = 0; seed < total; seed++) {
      List<HealthRecord.Encounter> encounters = runUntilResolved(
          patient(seed, ageInMonths, weight, BACTERIAL, reactions), "Antibiotic_Age_Check");
      assertEquals(orders, encounters.get(0).medications.size());
      for (HealthRecord.Encounter followUp : encounters.subList(1, encounters.size())) {
        assertTrue(followUp.medications.isEmpty());
      }
      if (encounters.size() > 1) {
        failed++;
      }
    }
    assertTrue(failed > 0 && failed < total);
  }

  @Test
  public void failedCourseIsReassessedWithoutAnotherAutomaticCourse() {
    assertFailedCourseIsNotRepeated(36, 14.0, 1, (String[]) null);
    assertFailedCourseIsNotRepeated(36, 14.0, 2, RASH);
    assertFailedCourseIsNotRepeated(36, 14.0, 1, WHEAL);
    assertFailedCourseIsNotRepeated(480, 70.0, 1, (String[]) null);
    assertFailedCourseIsNotRepeated(480, 70.0, 1, RASH);
  }

  @Test
  public void unresolvedUntreatedInfectionIsTreatedOnlyAtTheFirstFollowUp() {
    int followedUp = 0;
    int followedUpAgain = 0;
    for (long seed = 0; seed < 100; seed++) {
      List<HealthRecord.Encounter> encounters = runUntilResolved(
          patient(seed, 480, 70.0, BACTERIAL, (String[]) null), "End_Encounter");
      for (int i = 0; i < encounters.size(); i++) {
        assertEquals(i == 1 ? 1 : 0, encounters.get(i).medications.size());
      }
      followedUp += encounters.size() > 1 ? 1 : 0;
      followedUpAgain += encounters.size() > 2 ? 1 : 0;

      Person infant = patient(seed, 0, 4.0, BACTERIAL, (String[]) null);
      for (HealthRecord.Encounter encounter : runUntilResolved(infant, "End_Encounter")) {
        assertTrue(encounter.medications.isEmpty() || infant.ageInMonths(encounter.start) >= 6);
      }
    }
    assertTrue(followedUp > followedUpAgain && followedUpAgain > 0);
  }

  private static String reassess(String... newestFirst) {
    Person person = notAllergic(480, 70.0, BACTERIAL);
    person.history = new LinkedList<>();
    for (String state : newestFirst) {
      person.history.add(sinusitis.getState(state));
    }
    return sinusitis.getState("Reassess_Infection").transition(person, TIME);
  }

  @Test
  public void reassessmentOnlyLooksAtTreatmentInTheCurrentEpisode() {
    assertEquals("End_Encounter",
        reassess("Infection_Follow_Up", "End_Antibiotic", "Doctor_Visit"));
    assertEquals("Antibiotic_Age_Check",
        reassess("Infection_Follow_Up", "End_Encounter", "Doctor_Visit", "End_Antibiotic"));
  }
}
