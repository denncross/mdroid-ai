package com.mdroid.ai;
import java.util.Locale;
/** Pure localhost URL normalization for open_local_web. */
final class LocalWebUrl {
 private LocalWebUrl(){}
 static String normalize(String input){
  String s=input==null?"":input.trim();
  if(s.isEmpty()) return LocalWebActivity.DEFAULT_URL;
  // strip markdown/backticks/quotes
  s=s.replace("`","").replace("\"","").replace("'","");
  String low=s.toLowerCase(Locale.ROOT);
  if(low.startsWith("http://")||low.startsWith("https://")){
   String rest=s.substring(s.indexOf("://")+3);
   String hostport=rest.split("[/?#]",2)[0].toLowerCase(Locale.ROOT);
   String host=hostport;
   if(host.startsWith("[")){int e=host.indexOf(']'); host=e>0?host.substring(1,e):host;}
   else host=host.split(":",2)[0];
   if(!host.equals("127.0.0.1")&&!host.equals("localhost")&&!host.equals("::1")) return null;
   return s.replace(" ","%20");
  }
  if(s.contains("://")||low.startsWith("javascript:")||low.startsWith("data:")||low.startsWith("file:")) return null;
  if(s.startsWith("/root/output/")) s=s.substring("/root/output".length());
  else if(s.equals("/root/output")) s="/";
  else if(s.startsWith("root/output/")) s="/"+s.substring("root/output/".length());
  else if(!s.startsWith("/")) s="/"+s;
  if(s.contains("..")) return null;
  return LocalWebActivity.DEFAULT_URL+s.replace(" ","%20");
 }
 static String extract(String text){
  if(text==null) return null;
  java.util.regex.Matcher m=java.util.regex.Pattern.compile("https?://(?:127\\.0\\.0\\.1|localhost):\\d+[^\\s\"'`)\\]]*").matcher(text);
  return m.find()?normalize(m.group()):null;
 }
}
