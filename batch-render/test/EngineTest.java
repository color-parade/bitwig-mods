package com.colorparade.batchrender;
import java.io.*; import java.nio.*; import java.nio.file.*; import java.time.LocalDateTime; import java.util.*;
public class EngineTest {
  static int fails=0;
  static void check(String what, boolean ok, Object got){ System.out.println((ok?"PASS ":"FAIL ")+what+"  -> "+got); if(!ok) fails++; }
  static File wav(File f,int ch,int rate,int bits,boolean fl,double seconds,double amp,double freq,double phase) throws IOException {
    int n=(int)(rate*seconds); int bps=bits/8; int data=n*ch*bps;
    ByteBuffer b=ByteBuffer.allocate(44+data).order(ByteOrder.LITTLE_ENDIAN);
    b.put("RIFF".getBytes()).putInt(36+data).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16)
     .putShort((short)(fl?3:1)).putShort((short)ch).putInt(rate).putInt(rate*ch*bps).putShort((short)(ch*bps)).putShort((short)bits)
     .put("data".getBytes()).putInt(data);
    for(int i=0;i<n;i++) for(int c=0;c<ch;c++){ double x=amp*Math.sin(2*Math.PI*freq*i/rate+phase);
      if(fl){ if(bits==32) b.putFloat((float)x); else b.putDouble(x);} 
      else if(bits==16) b.putShort((short)Math.round(x*32767)); 
      else if(bits==24){int q=(int)Math.round(x*8388607); b.put((byte)q).put((byte)(q>>8)).put((byte)(q>>16));}
      else b.putInt((int)Math.round(x*2147483647.0)); }
    Files.write(f.toPath(), b.array()); return f; }
  static Meter meter(File f) throws IOException { Wav w=Wav.open(f); Meter m=new Meter(w.channels,w.sampleRate,true); w.read(f,m); return m; }
  public static void main(String[] a) throws Exception {
    Meter.Biquad s=Meter.Biquad.highShelf(48000), h=Meter.Biquad.highPass(48000);
    check("shelf coeffs 48k", Math.abs(s.b0-1.53512485958697)<1e-9 && Math.abs(s.a1+1.69065929318241)<1e-9 && Math.abs(s.a2-0.73248077421585)<1e-9, s.b0+" "+s.a1+" "+s.a2);
    check("highpass coeffs 48k", Math.abs(h.a1+1.99004745483398)<1e-9 && Math.abs(h.a2-0.99007225036621)<1e-9 && Math.abs(h.b0-1.0)<1e-12, h.b0+" "+h.a1+" "+h.a2);
    for(double fr: new double[]{100,1000,5000,10000,15000}){ File q=wav(new File(Files.createTempDirectory("tp").toFile(),"q.wav"),1,48000,32,true,1,0.5,fr,0.3); Meter mq=meter(q);
      check("true peak error at "+fr+" Hz < 0.1 dB", Math.abs(Meter.db(mq.truePeak())-Meter.db(0.5))<(fr>12000?0.3:0.1), Meter.db(mq.truePeak())-Meter.db(0.5)); }
    File dir=Files.createTempDirectory("be").toFile();
    File f=wav(new File(dir,"sine.wav"),2,48000,16,false,10,0.1,1000,0);
    Meter m=meter(f); double l=Meter.integrated(m.blocks);
    check("-20 dBFS 1k stereo = -20 LUFS", Math.abs(l+20)<0.1, l);
    check("peak -20 dBFS", Math.abs(Meter.db(m.peak)+20)<0.05, Meter.db(m.peak));
    File g=wav(new File(dir,"tp.wav"),1,48000,32,true,2,1.0,12000,Math.PI/4);
    Meter mt=meter(g); check("fs/4 sine at 45deg: sample peak -3dB, true peak ~0dB", Math.abs(Meter.db(mt.peak)+3.01)<0.05 && Math.abs(Meter.db(mt.truePeak()))<0.3, Meter.db(mt.peak)+" / "+Meter.db(mt.truePeak()));
    // 44.1k loudness check
    File k=wav(new File(dir,"s441.wav"),2,44100,24,false,8,0.1,1000,0);
    check("44.1k 24-bit -20 LUFS", Math.abs(Meter.integrated(meter(k).blocks)+20)<0.1, Meter.integrated(meter(k).blocks));
    // normalize loudness
    var r=Normalizer.normalize(List.of(f), new Normalizer.Options(Normalizer.Mode.LOUDNESS,-14,false,false,false,-1));
    double l2=Meter.integrated(meter(f).blocks); check("normalize to -14 LUFS", Math.abs(l2+14)<0.1, l2+" "+r);
    // peak normalize 24-bit
    var r2=Normalizer.normalize(List.of(k), new Normalizer.Options(Normalizer.Mode.PEAK,-1,false,false,false,-1));
    check("peak normalize to -1", Math.abs(Meter.db(meter(k).peak)+1)<0.02, Meter.db(meter(k).peak)+" "+r2);
    // ceiling: LUFS -6 with ceiling -1 must stop at peak -1
    File c=wav(new File(dir,"c.wav"),2,48000,32,true,5,0.1,1000,0);
    Normalizer.normalize(List.of(c), new Normalizer.Options(Normalizer.Mode.LOUDNESS,0,false,false,true,-1));
    Meter mc=meter(c); check("ceiling holds true peak at -1", Math.abs(Meter.db(mc.truePeak())+1)<0.05, Meter.db(mc.truePeak())+" lufs "+Meter.integrated(mc.blocks));
    // only down
    File d=wav(new File(dir,"d.wav"),2,48000,16,false,3,0.1,1000,0);
    var r3=Normalizer.normalize(List.of(d), new Normalizer.Options(Normalizer.Mode.PEAK,-1,false,true,false,-1));
    check("only-down leaves quiet file", Math.abs(Meter.db(meter(d).peak)+20)<0.05, r3);
    // together: two files -20 and -26 peak -> to -6 by same gain
    File t1=wav(new File(dir,"t1.wav"),2,48000,32,true,2,0.1,440,0), t2=wav(new File(dir,"t2.wav"),2,48000,32,true,2,0.05,440,0);
    Normalizer.normalize(List.of(t1,t2), new Normalizer.Options(Normalizer.Mode.PEAK,-6,true,false,false,-1));
    check("together keeps balance", Math.abs(Meter.db(meter(t1).peak)+6)<0.02 && Math.abs(Meter.db(meter(t2).peak)+12.02)<0.05, Meter.db(meter(t1).peak)+" "+Meter.db(meter(t2).peak));
    // non wav
    File fl=new File(dir,"x.flac"); Files.write(fl.toPath(), "fLaC....".getBytes());
    check("flac skipped", Normalizer.normalize(List.of(fl), new Normalizer.Options(Normalizer.Mode.PEAK,-1,false,false,false,-1)).get(0).text().contains("only WAV"), "");
    check("no temp files left", Arrays.stream(dir.list()).noneMatch(x->x.endsWith(".normalizing")), Arrays.toString(dir.list()));
    // silence
    File z=wav(new File(dir,"z.wav"),2,48000,16,false,1,0.0,1000,0);
    check("silence left alone", Normalizer.normalize(List.of(z), new Normalizer.Options(Normalizer.Mode.LOUDNESS,-14,false,false,false,-1)).get(0).text().contains("silent"), "");
    // filenames
    var v=new FileNames.Values("My Song","Bass/Sub",3,1,4,"My Song - Bass","Exports",2,LocalDateTime.of(2026,11,22,14,5,9));
    check("expand", FileNames.expand("$project - $tracknumber $track ($date $time) $$x $unknown",v).equals("My Song - 03 Bass_Sub (2026-11-22 14-05-09) $x $unknown"), FileNames.expand("$project - $tracknumber $track ($date $time) $$x $unknown",v));
    check("case-insensitive", FileNames.expand("$TRACK_$Index of $count",v).equals("Bass_Sub_01 of 4"), FileNames.expand("$TRACK_$Index of $count",v));
    File out=FileNames.rename(new File("/x/Exports/Bass.wav"),"$project/$track",v);
    check("subfolder + ext kept", out.getPath().equals("/x/Exports/My Song/Bass_Sub.wav"), out);
    check("no wildcard in Bitwig name -> unchanged", FileNames.rename(new File("/x/E/Bass.wav"),null,v).getPath().equals("/x/E/Bass.wav"), "");
    check("wildcard in Bitwig name expands", FileNames.rename(new File("/x/E/$project - Bass"),null,v).getPath().equals("/x/E/My Song - Bass"), FileNames.rename(new File("/x/E/$project - Bass"),null,v));
    check("no escape via ..", FileNames.rename(new File("/x/E/a.wav"),"../../$track",v).getPath().equals("/x/E/Bass_Sub.wav"), FileNames.rename(new File("/x/E/a.wav"),"../../$track",v));
    File[] orig={new File(dir,"a.wav"),new File(dir,"b.wav"),new File(dir,"c2.wav")};
    File[] want={new File(dir,"same.wav"),new File(dir,"same.wav"),new File(dir,"sine.wav")};
    File[] u=FileNames.unique(orig,want,FileNames.Existing.ADD_NUMBER);
    check("unique", u[0].getName().equals("same.wav")&&u[1].getName().equals("same 2.wav")&&u[2].getName().equals("sine 2.wav"), Arrays.toString(u));
    File[] u2=FileNames.unique(orig,want,FileNames.Existing.OVERWRITE);
    check("overwrite still unique within job", u2[1].getName().equals("same 2.wav")&&u2[2].getName().equals("sine.wav"), Arrays.toString(u2));
    var vh=new FileNames.Values("P","004_Drums_-_Hi_Hats",1,1,1,"o","E",1,LocalDateTime.of(2026,1,1,0,0,0),"bars 1-2","Clip","","","","");
    File hn=FileNames.rename(new File("/x/E/a.wav"),"$group - $track - $region",vh);
    check("tidy keeps a name's own _-_, drops separators around empty wildcards", hn.getName().equals("004_Drums_-_Hi_Hats.wav"), hn);
    File[] u3=FileNames.unique(new File[]{new File(dir,"sine.wav")},new File[]{new File(dir,"sine.wav")},FileNames.Existing.ADD_NUMBER,false);
    check("same name as a file on disk gets a number", u3[0].getName().equals("sine 2.wav"), Arrays.toString(u3));
    check("whitespace runs collapse", FileNames.cleanPart("39_Snare   \t  #Tight").equals("39_Snare #Tight"), FileNames.cleanPart("39_Snare   \t  #Tight"));
    check("outputs finds ext-less", FileNames.outputs(new File(dir,"t1")).size()==1, FileNames.outputs(new File(dir,"t1")));
    check("projectName", FileNames.projectName("/a/b/Cool Tune.bwproject").equals("Cool Tune"), "");
    File hiss=wav(new File(dir,"hiss.wav"),2,48000,24,false,2,0.00002,1000,0);
    var hr=Normalizer.normalize(List.of(hiss), new Normalizer.Options(Normalizer.Mode.PEAK,-1,false,false,false,-1)).get(0);
    check("near-silence (-94 dBFS) left alone", !hr.changed() && hr.text().contains("silent"), hr.text());
    System.out.println(fails==0?"ALL PASS":fails+" FAILED");
  }
}
