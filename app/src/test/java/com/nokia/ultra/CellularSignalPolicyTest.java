package com.nokia.ultra;

import static com.nokia.ultra.CellularSignalPolicy.Radio.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class CellularSignalPolicyTest {
  private static CellularSignalPolicy.Reading reading(CellularSignalPolicy.Radio radio, int level) {
    return new CellularSignalPolicy.Reading(radio, level, true);
  }

  private static int select(
      int aggregate, CellularSignalPolicy.Radio radio, CellularSignalPolicy.Reading... readings) {
    return CellularSignalPolicy.select(aggregate, radio, Arrays.asList(readings));
  }

  @Test
  public void registeredLteUsesItsSystemLevelInsteadOfUnrelatedWeakPrimary() {
    assertEquals(4, select(2, LTE, reading(GSM, 2), reading(LTE, 4)));
    assertEquals(4, select(3, LTE, reading(CDMA, 3), reading(LTE, 4)));
  }

  @Test
  public void selectingServingRadioNeitherTakesMinimumNorMaximum() {
    assertEquals(3, select(1, WCDMA, reading(GSM, 1), reading(WCDMA, 3), reading(LTE, 4)));
    assertEquals(1, select(4, GSM, reading(GSM, 1), reading(LTE, 4)));
  }

  @Test
  public void nsaLteAndNrRetainAndroidPrimaryRadioPolicy() {
    assertEquals(2, select(2, LTE, reading(LTE, 4), reading(NR, 3)));
    assertEquals(4, select(4, LTE, reading(LTE, 2), reading(NR, 4)));
    assertEquals(0, select(0, LTE, reading(LTE, 4), reading(NR, 4)));
    assertEquals(3, select(-1, LTE, reading(LTE, 3), reading(NR, 4)));
  }

  @Test
  public void registeredStandaloneNrSelectsNrRatherThanLte() {
    assertEquals(4, select(2, NR, reading(LTE, 2), reading(NR, 4)));
    assertEquals(1, select(4, NR, reading(LTE, 4), reading(NR, 1)));
  }

  @Test
  public void unknownOrMissingServingMeasurementUsesAggregate() {
    assertEquals(3, select(3, UNKNOWN, reading(GSM, 1), reading(LTE, 4)));
    assertEquals(2, select(2, WCDMA, reading(LTE, 4)));
    assertEquals(4, select(4, LTE));
    assertEquals(-1, select(-1, WCDMA, reading(LTE, 4)));
    assertEquals(-1, select(5, UNKNOWN, reading(LTE, 4)));
  }

  @Test
  public void invalidMeasurementsNeverManufactureFullBars() {
    assertEquals(2, select(2, LTE, new CellularSignalPolicy.Reading(LTE, 4, false)));
    assertEquals(2, select(2, LTE, reading(LTE, 5)));
    assertEquals(-1, select(-1, LTE, reading(LTE, -1)));
    assertEquals(-1, select(-1, LTE, new CellularSignalPolicy.Reading(LTE, 4, false)));
    assertEquals(
        4, select(2, LTE, reading(LTE, 4), new CellularSignalPolicy.Reading(NR, 4, false)));
  }

  @Test
  public void validZeroRemainsZeroEvenWithStrongerOtherRadios() {
    assertEquals(0, select(4, LTE, reading(GSM, 4), reading(LTE, 0)));
    assertEquals(0, select(0, UNKNOWN, reading(LTE, 4)));
    assertEquals(0, select(-1, NR, reading(LTE, 4), reading(NR, 0)));
  }

  @Test
  public void eachSimAndRatChangeIsEvaluatedIndependently() {
    CellularSignalPolicy.Reading[] firstSim = {reading(LTE, 4), reading(GSM, 1)};
    CellularSignalPolicy.Reading[] secondSim = {reading(LTE, 2), reading(GSM, 3)};
    assertEquals(4, select(1, LTE, firstSim));
    assertEquals(2, select(3, LTE, secondSim));
    assertEquals(1, select(4, GSM, firstSim));
    assertEquals(3, select(2, GSM, secondSim));
  }

  @Test
  public void supportedNetworkTypesMapWithoutTreatingIwlanAsCellular() {
    assertEquals(GSM, CellularSignalPolicy.radioForNetworkType(16));
    assertEquals(WCDMA, CellularSignalPolicy.radioForNetworkType(15));
    assertEquals(TD_SCDMA, CellularSignalPolicy.radioForNetworkType(17));
    assertEquals(CDMA, CellularSignalPolicy.radioForNetworkType(14));
    assertEquals(LTE, CellularSignalPolicy.radioForNetworkType(13));
    assertEquals(LTE, CellularSignalPolicy.radioForNetworkType(19));
    assertEquals(NR, CellularSignalPolicy.radioForNetworkType(20));
    assertEquals(UNKNOWN, CellularSignalPolicy.radioForNetworkType(18));
    assertEquals(UNKNOWN, CellularSignalPolicy.radioForNetworkType(0));
    assertEquals(UNKNOWN, CellularSignalPolicy.radioForNetworkType(999));
  }

  @Test
  public void cachedCallbacksExpireAndCannotSurviveClockReset() {
    assertTrue(CellularSignalPolicy.cacheIsFresh(100, 100));
    assertTrue(CellularSignalPolicy.cacheIsFresh(100, 15_100));
    assertFalse(CellularSignalPolicy.cacheIsFresh(100, 15_101));
    assertFalse(CellularSignalPolicy.cacheIsFresh(-1, 100));
    assertFalse(CellularSignalPolicy.cacheIsFresh(100, 99));
  }
}
