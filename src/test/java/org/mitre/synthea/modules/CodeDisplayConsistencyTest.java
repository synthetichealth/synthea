package org.mitre.synthea.modules;

import static org.junit.Assert.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/**
 * Regression tests for terminology display consistency in generic modules.
 */
public class CodeDisplayConsistencyTest {

  @Test
  public void knownRxNormAndLoincCodesHaveConsistentDisplays() throws IOException {
    String[] moduleFiles = {
        "contraceptives/injectable_contraceptive.json",
        "kidney_transplant.json",
        "wellness_encounters.json",
        "colorectal_cancer.json",
        "congestive_heart_failure.json",
        "dialysis.json",
        "lung_cancer.json",
        "veteran_hyperlipidemia.json",
        "veteran_prostate_cancer.json"
    };

    Map<String, Set<String>> displaysByCode = new HashMap<>();
    for (String moduleFile : moduleFiles) {
      Path path = Paths.get("src/main/resources/modules", moduleFile);
      JsonElement module = JsonParser.parseString(Files.readString(path));
      collectCodeDisplays(module, displaysByCode);
    }

    assertEquals(Collections.singleton(
        "1 ML medroxyprogesterone acetate 150 MG/ML Injection"),
        displaysByCode.get("RxNorm|1000126"));
    assertEquals(Collections.singleton("Urea nitrogen [Mass/volume] in Blood"),
        displaysByCode.get("LOINC|6299-2"));
  }

  private static void collectCodeDisplays(JsonElement element,
      Map<String, Set<String>> displaysByCode) {
    if (element.isJsonObject()) {
      JsonObject object = element.getAsJsonObject();
      if (object.has("system") && object.has("code") && object.has("display")) {
        String key = object.get("system").getAsString() + "|"
            + object.get("code").getAsString();
        displaysByCode.computeIfAbsent(key, unused -> new HashSet<>())
            .add(object.get("display").getAsString());
      }
      for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
        collectCodeDisplays(entry.getValue(), displaysByCode);
      }
    } else if (element.isJsonArray()) {
      JsonArray array = element.getAsJsonArray();
      for (JsonElement child : array) {
        collectCodeDisplays(child, displaysByCode);
      }
    }
  }
}
