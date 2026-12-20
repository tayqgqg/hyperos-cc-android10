import java.io.*; import java.lang.reflect.*; import java.net.*; import java.util.*;
public class ApiCheck {
  static String d(Class<?> c){ if(c==void.class)return "V"; if(c==int.class)return "I"; if(c==long.class)return "J"; if(c==boolean.class)return "Z"; if(c==byte.class)return "B"; if(c==char.class)return "C"; if(c==short.class)return "S"; if(c==float.class)return "F"; if(c==double.class)return "D"; if(c.isArray())return "["+d(c.getComponentType()); return "L"+c.getName().replace('.','/')+";"; }
  static String sig(Class<?>[] p, Class<?> r){ StringBuilder s=new StringBuilder("("); for(Class<?> x:p)s.append(d(x)); return s.append(")").append(d(r)).toString(); }
  static Map<String,Class<?>> cache=new HashMap<>();
  static boolean has(ClassLoader cl,String cn,String name,String desc,Set<String> seen){
    if(!seen.add(cn))return false; Class<?> c;
    try{ c=Class.forName(cn.replace('/','.'),false,cl);}catch(Throwable t){return false;}
    try{
      if(name.equals("<init>")){ for(Constructor<?> k:c.getDeclaredConstructors()) if(sig(k.getParameterTypes(),void.class).equals(desc))return true; return false;}
      for(Method m:c.getDeclaredMethods()) if(m.getName().equals(name)&&sig(m.getParameterTypes(),m.getReturnType()).equals(desc))return true;
    }catch(Throwable t){}
    try{ if(c.getSuperclass()!=null && has(cl,c.getSuperclass().getName(),name,desc,seen))return true; for(Class<?> i:c.getInterfaces()) if(has(cl,i.getName(),name,desc,seen))return true;}catch(Throwable t){}
    return false;
  }
  static boolean cls(ClassLoader cl,String cn){ try{Class.forName(cn.replace('/','.'),false,cl);return true;}catch(Throwable t){return false;} }
  public static void main(String[] a) throws Exception {
    ClassLoader c29=new URLClassLoader(new URL[]{new File(a[0]).toURI().toURL()},ClassLoader.getPlatformClassLoader());
    ClassLoader c34=new URLClassLoader(new URL[]{new File(a[1]).toURI().toURL()},ClassLoader.getPlatformClassLoader());
    BufferedReader r=new BufferedReader(new FileReader(a[2])); String l; PrintWriter o=new PrintWriter(a[3]);
    while((l=r.readLine())!=null){ String[] p=l.split("\t"); String cn=p[0].substring(1,p[0].length()-1);
      boolean ok29=has(c29,cn,p[1],p[2],new HashSet<>());
      String st; if(ok29) st="OK29"; else { boolean ok34=has(c34,cn,p[1],p[2],new HashSet<>()); boolean cl29=cls(c29,cn); st = ok34 ? (cl29?"NEWAPI_METHOD":"NEWAPI_CLASS") : (cls(c34,cn)||cl29 ? "HIDDEN_METHOD":"HIDDEN_CLASS"); }
      o.println(st+"\t"+l); }
    o.close();
  }
}
