package com.nokia.ultra;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
public class TtpodSourcePolicyTest {
  private boolean accepted(String value){byte[] bytes=value.getBytes(StandardCharsets.US_ASCII);return TtpodSourcePolicy.audioHeader(bytes,bytes.length);}
  @Test public void errorPayloadsAreNotPlayableBinaryAudio(){assertFalse(accepted("{\"code\":403,\"msg\":\"unavailable\"}"));assertFalse(accepted("<!DOCTYPE html>error"));assertFalse(TtpodSourcePolicy.audioHeader(new byte[0],0));}
  @Test public void commonAudioSignaturesAreAccepted(){assertTrue(accepted("ID3tag"));assertTrue(accepted("fLaCdata"));assertTrue(accepted("OggSdata"));assertTrue(accepted("RIFF1234WAVE"));assertTrue(accepted("0000ftypM4A "));assertTrue(TtpodSourcePolicy.audioHeader(new byte[]{(byte)0xff,(byte)0xfb},2));}
}
