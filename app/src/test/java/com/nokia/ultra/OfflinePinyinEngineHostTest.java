package com.nokia.ultra;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Standalone production-engine tests; run via tools/test-offline-pinyin.py, no Android/Gradle. */
public final class OfflinePinyinEngineHostTest {
  private static int checks;
  private static void check(boolean condition, String message) {
    checks++;
    if (!condition) throw new AssertionError(message);
  }
  private static void equal(Object expected, Object actual, String message) {
    check(expected.equals(actual), message + ": expected " + expected + ", got " + actual);
  }
  private static String choose(OfflinePinyinEngine engine, String text) {
    do {
      List<OfflinePinyinEngine.Candidate> candidates = engine.candidates();
      for (int i = 0; i < candidates.size(); i++) {
        if (candidates.get(i).text.equals(text)) return engine.select(i);
      }
    } while (engine.nextPage());
    throw new AssertionError("Missing candidate " + text + " for " + engine.composition());
  }
  private static void expectBadDictionary(String data) throws Exception {
    try {
      OfflinePinyinEngine.load(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
      throw new AssertionError("Accepted corrupt dictionary: " + data);
    } catch (IOException expected) { checks++; }
  }

  public static void main(String[] args) throws Exception {
    long started = System.nanoTime();
    OfflinePinyinEngine.Dictionary dictionary;
    try (FileInputStream stream = new FileInputStream(args[0])) {
      dictionary = OfflinePinyinEngine.load(stream);
    }
    long loaded = System.nanoTime();
    check(dictionary.size() > 50000, "Dictionary is real, broad offline data");
    OfflinePinyinEngine engine = new OfflinePinyinEngine(dictionary);
    check(!engine.hasComposition() && engine.candidates().isEmpty(), "Starts empty");
    check(!engine.backspace() && !engine.nextPage() && !engine.previousPage(), "Empty navigation safe");
    equal("", engine.select(0), "Empty select safe");

    check(engine.append("nihaozhongguo"), "Continuous multiword pinyin accepted");
    equal("你好", choose(engine, "你好"), "First word commits");
    equal("zhongguo", engine.composition(), "Unconsumed pinyin retained");
    equal("中国", choose(engine, "中国"), "Second word commits");
    check(!engine.hasComposition(), "Composition empty after second commit");
    engine.append("zhangsanfeng");
    equal("张", choose(engine, "张"), "Can choose just a surname from continuous name");
    equal("sanfeng", engine.composition(), "Name tail preserved");
    equal("三", choose(engine, "三"), "Arbitrary name second character");
    equal("feng", engine.composition(), "Final name syllable preserved");
    equal("丰", choose(engine, "丰"), "Arbitrary name final character");
    engine.append("wangxiaoming");
    equal("王小明", choose(engine, "王小明"), "Common full name available");

    for (String spelling : new String[] {"lv", "lü", "lu:", "LV"}) {
      engine.clear(); engine.append(spelling);
      equal("吕", choose(engine, "吕"), "ü surname input via " + spelling);
    }
    engine.append("chongqing");
    equal("重庆", choose(engine, "重庆"), "Polyphonic word pronunciation");
    engine.append("yinhang");
    equal("银行", choose(engine, "银行"), "Polyphonic hang in bank");
    engine.append("ni'");
    equal("你", choose(engine, "你"), "Trailing separator terminates an exact syllable");
    check(!engine.hasComposition(), "Trailing separator consumed with selected character");
    engine.append("xi'an");
    equal("西安", choose(engine, "西安"), "Explicit apostrophe boundary");
    engine.append("xi'anren");
    equal("西安", choose(engine, "西安"), "Partial explicit-boundary phrase");
    equal("ren", engine.composition(), "Boundary consumed without deleting tail");
    engine.clear(); engine.append("xi'an");
    do {
      for (OfflinePinyinEngine.Candidate candidate : engine.candidates())
        check(!candidate.text.equals("先"), "Boundary forbids xian single-syllable candidate");
    } while (engine.nextPage());

    engine.clear(); engine.append("niha");
    equal("你好", choose(engine, "你好"), "Incomplete final syllable can complete a word");
    engine.append("shi"); engine.setPageSize(4);
    check(engine.candidateCount() > 40, "Common syllable has broad candidates");
    List<OfflinePinyinEngine.Candidate> first = engine.candidates();
    String firstText = first.get(0).text;
    int total = 0;
    Set<String> seen = new HashSet<>();
    do {
      for (OfflinePinyinEngine.Candidate candidate : engine.candidates()) {
        check(seen.add(candidate.text + ":" + candidate.consumed), "No duplicate candidates across pages");
        total++;
      }
    } while (engine.nextPage());
    equal(engine.candidateCount(), total, "Every candidate reachable by paging");
    check(!engine.nextPage(), "Does not overflow last page");
    while (engine.previousPage()) { }
    equal(firstText, engine.candidates().get(0).text, "Previous page round trip stable");
    check(!engine.previousPage(), "Does not underflow first page");
    int countBefore = engine.candidateCount();
    equal("", engine.select(-1), "Invalid candidate cannot commit");
    equal("", engine.select(999), "Out-of-range candidate cannot commit");
    equal(countBefore, engine.candidateCount(), "Invalid selection preserves candidate set");
    check(engine.nextPage(), "Can move away from first page");
    check(engine.backspace(), "Backspace consumes composing letter");
    equal("sh", engine.composition(), "Backspace changes pinyin first");
    equal(0, engine.pageIndex(), "Editing resets page index");
    engine.backspace(); engine.backspace();
    check(!engine.backspace(), "Host may erase committed text only after pinyin emptied");
    engine.append("ni"); engine.clear();
    check(engine.candidates().isEmpty() && engine.composition().isEmpty(), "Clear discards only composition");
    check(!engine.append("ab3") && !engine.append("'") && !engine.append(" "), "Invalid input atomic rejection");
    engine.append("ni");
    check(!engine.append("ha!"), "Reject punctuation without partially appending");
    equal("ni", engine.composition(), "Atomic append preserved composition");
    engine.append("'");
    check(!engine.append("'"), "Duplicate separator rejected");
    engine.clear();
    for (int i = 0; i < OfflinePinyinEngine.MAX_COMPOSITION_LENGTH; i++) check(engine.append('a'), "Bounded input accepts capacity");
    check(!engine.append('a'), "Composition length bounded");
    engine.clear();

    // Standard ordinary Mandarin syllables, including less common syllables used in names.
    String syllables = "a ai an ang ao ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong chou chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan dui dun duo e ei en eng er fa fan fang fei fen feng fo fou fu ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun ka kai kan kang kao ke ken keng kong kou ku kua kuai kuan kuang kui kun kuo la lai lan lang lao le lei leng li lia lian liang liao lie lin ling liu long lou lu luan lun luo lv lve ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu na nai nan nang nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nuan nuo nv nve o ou pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun ran rang rao re ren reng ri rong rou ru ruan rui run ruo sa sai san sang sao se sen seng sha shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang shui shun shuo si song sou su suan sui sun suo ta tai tan tang tao te teng ti tian tiao tie ting tong tou tu tuan tui tun tuo wa wai wan wang wei wen weng wo wu xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun za zai zan zang zao ze zei zen zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo";
    for (String syllable : syllables.split(" ")) {
      engine.clear(); engine.append(syllable);
      boolean exactCharacter = false;
      do {
        for (OfflinePinyinEngine.Candidate candidate : engine.candidates()) {
          if (candidate.text.length() == 1 && candidate.pinyin.equals(syllable) && !candidate.completion) exactCharacter = true;
        }
      } while (!exactCharacter && engine.nextPage());
      check(exactCharacter, "Common syllable complete: " + syllable);
    }
    engine.clear(); engine.append("da");
    equal("龘", choose(engine, "龘"), "Rare BMP name character retained");
    OfflinePinyinEngine independent = new OfflinePinyinEngine(dictionary);
    engine.append("ni"); independent.append("hao");
    equal("ni", engine.composition(), "Shared dictionary, independent editor compositions");
    equal("hao", independent.composition(), "No cross-field composition leakage");

    check(OfflinePinyinEngine.allowsChinese(1), "Ordinary text allows Chinese");
    check(OfflinePinyinEngine.allowsChinese(0x20001), "Multiline text allows Chinese");
    check(OfflinePinyinEngine.allowsChinese(0x61), "Person-name field allows Chinese");
    for (int type : new int[] {0, 2, 3, 4, 0x81, 0x91, 0xe1, 0x21, 0xd1, 0x11, 0x12})
      check(!OfflinePinyinEngine.allowsChinese(type), "Restricted input forbids Chinese: " + type);
    expectBadDictionary("");
    expectBadDictionary("ni\t你\n");
    expectBadDictionary("ni\t你\t-1\n");
    expectBadDictionary("ni!\t你\t1\n");
    expectBadDictionary("ni\t\t1\n");
    expectBadDictionary("ni\t你\tnan\n");
    try { engine.setPageSize(0); throw new AssertionError("Invalid page size accepted"); }
    catch (IllegalArgumentException expected) { checks++; }
    long complete = System.nanoTime();
    System.out.println("PASS: " + checks + " checks; dictionary " + dictionary.size() + " entries; load "
        + ((loaded - started) / 1000000) + " ms; full tests " + ((complete - loaded) / 1000000) + " ms");
  }
}
