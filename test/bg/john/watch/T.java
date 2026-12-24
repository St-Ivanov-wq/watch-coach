package bg.john.watch;
import java.util.*;
public class T {
  static void ok(boolean b,String n){ if(!b) throw new AssertionError(n); System.out.println("ok "+n); }
  static long at(int d,int h,int m){Calendar c=Calendar.getInstance();c.clear();c.set(2026,11,d,h,m,0);return c.getTimeInMillis();}
  public static void main(String[] x){
    ok(Proto.hex(Proto.vibrate(true)).equals("DF 00 06 F5 02 01 0B 00 01 01"),"vibrate = frame that worked on the real watch");
    ok(Proto.hex(Proto.call(true,"John")).equals("DF 00 0B 94 02 01 11 00 06 01 00 4A 6F 68 6E"),"call");
    Calendar c=Calendar.getInstance();c.clear();c.set(2026,11,24,21,37,58);
    System.out.println("TIME "+Proto.hex(Proto.time(c)));
    System.out.println("WEATHER "+Proto.hex(Proto.weather(c,5,-3,4,1,"Горна Малина",false)));
    ok(new String(Proto.text("ябълка🍎x",7),Proto.UTF8).equals("ябъ"),"text cut");
    ok(new String(Proto.text("a🍎b",9),Proto.UTF8).equals("ab"),"emoji dropped");
    ok(Proto.temp(-10,true)==14,"fahrenheit");
    ok(Proto.button(Proto.frame(0x0C,0x0D,new byte[]{1}))==Proto.NEXT && Proto.button(new byte[]{1,2})==0,"buttons");
    // 24 Dec 2026 is a Thursday
    ok(Calc.nextAlarm(at(24,21,0),7,0,0)==at(25,7,0),"once tomorrow");
    ok(Calc.nextAlarm(at(24,21,0),22,0,0)==at(24,22,0),"once today");
    ok(Calc.nextAlarm(at(24,21,0),7,0,1)==at(28,7,0),"next Monday");
    ok(Calc.nextAlarm(at(24,7,0),7,0,8)==at(31,7,0),"same day next week");
    ok(Calc.nextWater(at(24,21,0),60,9,21)==at(25,9,0),"water next morning");
    ok(Calc.nextWater(at(24,10,30),45,9,21)==at(24,11,15),"water grid");
    ok(Calc.clock(3725).equals("1:02:05")&&Calc.clock(65).equals("1:05"),"clock");
    Random r=new Random(1); Calc.Track t=new Calc.Track(); double lat=42.69;
    for(int i=0;i<=1800;i++){ lat=42.69+i*2.8/111195; t.add(lat+r.nextGaussian()*1.5/111195,23.3+r.nextGaussian()*1.5/81700,6,i*1000L);}
    System.out.printf("run 5040 m simulated -> %.0f m%n",t.meters); ok(Math.abs(t.meters-5040)<250,"distance within 5%");
    t=new Calc.Track(); for(int i=0;i<=600;i++) t.add(42.69+r.nextGaussian()*1.5/111195,23.3,12,i*1000L);
    System.out.printf("standing 10 min -> %.0f m%n",t.meters); ok(t.meters<60,"drift");
    t=new Calc.Track(); t.add(42.69,23.3,5,0); t.add(42.70,23.3,5,1000); ok(t.meters==0,"jump ignored");
  }}
