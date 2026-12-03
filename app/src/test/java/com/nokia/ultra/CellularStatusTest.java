package com.nokia.ultra;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class CellularStatusTest {
  @Test
  public void signalLevelsAreBoundedAndUnavailableValuesStayUnknown() {
    assertEquals(0, CellularStatus.normalizeLevel(0));
    assertEquals(1, CellularStatus.normalizeLevel(1));
    assertEquals(2, CellularStatus.normalizeLevel(2));
    assertEquals(3, CellularStatus.normalizeLevel(3));
    assertEquals(4, CellularStatus.normalizeLevel(4));
    assertEquals(-1, CellularStatus.normalizeLevel(-1));
    assertEquals(-1, CellularStatus.normalizeLevel(5));
  }

  @Test
  public void dataOnlyCellularRegistrationCountsWithoutInventingRadioPower() {
    assertEquals(0, CellularStatus.registeredServiceState(1, true));
    assertEquals(0, CellularStatus.registeredServiceState(2, true));
    assertEquals(1, CellularStatus.registeredServiceState(1, false));
    assertEquals(-1, CellularStatus.registeredServiceState(-1, false));
    assertEquals(3, CellularStatus.registeredServiceState(3, true));
  }

  @Test
  public void cachedSignalNeverSurvivesUnknownLostEmergencyOrPoweredOffService() {
    for (int unavailableState : new int[] {-1, 1, 2, 3}) {
      assertEquals(-1, CellularStatus.signalLevelForState(false, false, unavailableState, 4));
    }
    assertEquals(-1, CellularStatus.signalLevelForState(true, false, 0, 4));
    assertEquals(-1, CellularStatus.signalLevelForState(false, true, 0, 4));
    assertEquals(-1, CellularStatus.signalLevelForState(false, false, 0, -1));
    assertEquals(0, CellularStatus.signalLevelForState(false, false, 0, 0));
  }

  @Test
  public void independentSubscriptionSignalsNeverUseOtherCardsLevel() {
    assertEquals(1, CellularStatus.signalLevelForState(false, false, 0, 1));
    assertEquals(3, CellularStatus.signalLevelForState(false, false, 0, 3));
    assertEquals(-1, CellularStatus.signalLevelForState(false, false, 1, 4));
    assertEquals(-1, CellularStatus.signalLevelForState(false, false, 0, 6));
  }

  @Test
  public void roamingNetworkDoesNotOverrideRealSimIdentity() {
    assertEquals("中国电信", CellularStatus.chooseOperator("中国移动", "46011", "46011", ""));
    assertEquals("中国广电", CellularStatus.chooseOperator("中国移动", "", "46015", ""));
    assertEquals("T-Mobile", CellularStatus.chooseOperator("T-Mobile", "", "310260", ""));
    assertEquals("未知运营商", CellularStatus.chooseOperator("", "46099", "46099", ""));
  }

  @Test
  public void operatorUsesSimNameThenRealNetworkNameWithoutInventingOne() {
    assertEquals("SIM carrier", CellularStatus.chooseOperator("Roaming network", "SIM carrier"));
    assertEquals("Network carrier", CellularStatus.chooseOperator("Network carrier", "  "));
    assertEquals("未知运营商", CellularStatus.chooseOperator(null, ""));
  }

  @Test
  public void summaryReflectsAirplaneSimAndServiceState() {
    assertEquals(
        "飞行模式", CellularStatus.formatSummary(true, false, false, false, false, "Carrier", 4));
    assertEquals(
        "无SIM卡", CellularStatus.formatSummary(false, true, false, false, false, "Carrier", -1));
    assertEquals(
        "仅紧急呼叫", CellularStatus.formatSummary(false, false, true, false, true, "Carrier", -1));
    assertEquals(
        "无服务", CellularStatus.formatSummary(false, false, true, false, false, "Carrier", -1));
    assertEquals(
        "Carrier · 网络状态未知",
        CellularStatus.formatSummary(false, false, false, false, false, "Carrier", -1));
  }

  @Test
  public void chineseOperatorMappingUsesOnlyKnownSimMccMncAssignments() {
    assertEquals("中国移动", CellularStatus.chineseOperatorForMccMnc("46000"));
    assertEquals("中国移动", CellularStatus.chineseOperatorForMccMnc("46013"));
    assertEquals("中国联通", CellularStatus.chineseOperatorForMccMnc("46001"));
    assertEquals("中国电信", CellularStatus.chineseOperatorForMccMnc("46011"));
    assertEquals("中国广电", CellularStatus.chineseOperatorForMccMnc("46015"));
    assertEquals("", CellularStatus.chineseOperatorForMccMnc("46099"));
    assertEquals("", CellularStatus.chineseOperatorForMccMnc("310260"));
    assertEquals("", CellularStatus.chineseOperatorForMccMnc("bad"));
    assertEquals(
        CellularStatus.CarrierKey.CHINA_MOBILE, CellularStatus.carrierKeyForMccMnc("46000"));
    assertEquals(
        CellularStatus.CarrierKey.CHINA_BROADNET, CellularStatus.carrierKeyForMccMnc("46015"));
    assertEquals(CellularStatus.CarrierKey.UNKNOWN, CellularStatus.carrierKeyForMccMnc("46099"));
  }

  @Test
  public void carrierNamesTakePriorityOverUnderlyingMccMnc() {
    assertEquals("某个SIM名", CellularStatus.chooseOperator("漫游网络", "某个SIM名", "46000", "订阅运营商"));
    assertEquals("蜗牛移动", CellularStatus.chooseOperator("中国联通", "蜗牛移动", "46001", "中国联通"));
    assertEquals(
        "中国联通", CellularStatus.chooseOperator("Roaming network", "CHN-UNICOM", "46000", "Carrier"));
    assertEquals("中国联通", CellularStatus.chooseOperator("T-Mobile", "46001", "46001", "46001"));
    assertEquals("中国联通", CellularStatus.chooseOperator("", "46001", "46001", "46001"));
    assertEquals(
        CellularStatus.CarrierKey.UNKNOWN, CellularStatus.carrierKeyForOperator("蜗牛移动", "46001"));
    assertEquals(
        CellularStatus.CarrierKey.CHINA_UNICOM,
        CellularStatus.carrierKeyForOperator("CHN-UNICOM", "46001"));
  }

  @Test
  public void dualCardSummaryKeepsBothSlotsAndMarksOnlyDefaultDataCard() {
    CellularStatus.SimStatus first =
        new CellularStatus.SimStatus(10, 0, "同名", "中国移动", 3, true, true, false, 0, "中国移动 · 信号 3/4");
    CellularStatus.SimStatus second =
        new CellularStatus.SimStatus(
            11, 1, "同名", "中国移动", 2, false, true, false, 0, "中国移动 · 信号 2/4");

    String cards = CellularStatus.formatCardsSummary(Arrays.asList(first, second));

    assertEquals("SIM1（默认数据卡） · 中国移动 · 信号 3/4\nSIM2 · 中国移动 · 信号 2/4", cards);
    assertTrue(first.defaultData);
    assertFalse(second.defaultData);
    assertEquals("SIM1", first.slotLabel);
    assertEquals("SIM2", second.slotLabel);
    assertEquals(2, cards.split("\\n").length);
  }

  @Test
  public void unknownSlotDoesNotInventASecondSimLabel() {
    CellularStatus.SimStatus card =
        new CellularStatus.SimStatus(
            -1, -1, "默认订阅", "未知运营商", -1, false, false, false, -1, "未知运营商 · 网络状态未知");

    assertEquals("默认卡", card.slotLabel);
    assertEquals("默认卡 · 未知运营商 · 网络状态未知", CellularStatus.formatCardsSummary(Arrays.asList(card)));
  }

  @Test
  public void cardStateSummaryDoesNotInventServiceOrSignal() {
    CellularStatus.SimStatus card =
        new CellularStatus.SimStatus(7, 0, "我的卡", "运营商", -1, true, false, false, 1, "无服务");

    assertEquals("无服务", card.summary);
    assertEquals("SIM1（默认数据卡） · 无服务", CellularStatus.formatCardsSummary(Arrays.asList(card)));
  }
}
