package com.nokia.ultra;

/** Reject HTML/JSON error bodies disguised as generic binary audio downloads. */
final class TtpodSourcePolicy {
  private TtpodSourcePolicy() {}
  static boolean sameSong(String leftTitle, String leftArtist, String rightTitle, String rightArtist) {
    String lt=normalize(leftTitle), rt=normalize(rightTitle);
    if(lt.isEmpty() || rt.isEmpty() || !(lt.contains(rt)||rt.contains(lt))) return false;
    String la=normalize(leftArtist), ra=normalize(rightArtist);
    return !la.isEmpty() && !ra.isEmpty() && (la.contains(ra) || ra.contains(la));
  }
  private static String normalize(String value) {
    if(value==null) return "";
    return value.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\p{Punct}·、，。！？（）【】《》]+", "");
  }
  static boolean audioHeader(byte[] bytes, int length) {
    if (length < 2) return false;
    if ((bytes[0]&255)==255 && (bytes[1]&0xe0)==0xe0) return true; // MPEG / ADTS
    if (length>=3 && bytes[0]=='I' && bytes[1]=='D' && bytes[2]=='3') return true;
    if (length>=4 && ((bytes[0]=='O'&&bytes[1]=='g'&&bytes[2]=='g'&&bytes[3]=='S') || (bytes[0]=='f'&&bytes[1]=='L'&&bytes[2]=='a'&&bytes[3]=='C'))) return true;
    if (length>=12 && bytes[0]=='R'&&bytes[1]=='I'&&bytes[2]=='F'&&bytes[3]=='F'&&bytes[8]=='W'&&bytes[9]=='A'&&bytes[10]=='V'&&bytes[11]=='E') return true;
    return length>=8 && bytes[4]=='f'&&bytes[5]=='t'&&bytes[6]=='y'&&bytes[7]=='p';
  }
}
