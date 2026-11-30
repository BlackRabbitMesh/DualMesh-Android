package com.dualmesh.inspector;
import android.app.*;import android.os.*;import android.content.*;import android.provider.Settings;import android.widget.*;import java.io.*;import java.util.zip.*;
public class MainActivity extends Activity {
 TextView status;
 void button(LinearLayout l,String label,Runnable r){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());l.addView(b);}
 public void onCreate(Bundle b){super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(32,48,32,32);setContentView(l);status=new TextView(this);status.setText("DualMesh Inspector — local capture only. Screenshots may contain private messages and locations. Review before sharing. No network upload.");l.addView(status);
 button(l,"Enable Inspector accessibility",()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
 button(l,"Start comparison",()->{if(Inspector.instance==null){status.setText("Enable Inspector accessibility first.");return;}Inspector.instance.begin();});
 button(l,"Start guided deep capture",()->{if(Inspector.instance==null){status.setText("Enable Inspector accessibility first.");return;}Inspector.instance.beginGuided();status.setText("Guided capture active. Open KiekR or DualMesh TEST and browse screens. Return here to stop and export. Up to 100 changed screens.");});
 button(l,"Stop capture",()->{if(Inspector.instance!=null)Inspector.instance.stop();status.setText("Stopped. Export captured files below.");});
 button(l,"Export ZIP",()->{if(Inspector.instance!=null)Inspector.instance.stop();Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"DualMesh-Inspector.zip");startActivityForResult(i,7);});
 }
 protected void onActivityResult(int r,int c,Intent d){super.onActivityResult(r,c,d);if(r!=7||c!=RESULT_OK||d==null)return;try(ZipOutputStream z=new ZipOutputStream(getContentResolver().openOutputStream(d.getData()))){File[] fs=new File(getFilesDir(),"capture").listFiles();if(fs!=null)for(File f:fs){z.putNextEntry(new ZipEntry(f.getName()));try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)z.write(buf,0,n);}z.closeEntry();}status.setText("ZIP exported. Review before sharing.");}catch(Exception e){status.setText("Export failed: "+e.getMessage());}}
}