package com.dualmesh.hub;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;

import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import org.json.JSONObject;

public final class TerminalActivity extends Activity {
    private static final String ALIAS="DualMeshSshCredential";
    private final ExecutorService io=Executors.newCachedThreadPool();
    private final ExecutorService writes=Executors.newSingleThreadExecutor();
    private final LinkedHashMap<String,Connection> connections=new LinkedHashMap<>();
    private final ArrayList<String> commandHistory=new ArrayList<>();
    private HubUi ui;
    private WebView web;
    private TextView status;
    private Connection selected;
    private boolean ready, control;
    private int cols=80, rows=24;
    private String selection="";

    @Override public void onCreate(Bundle state) {
        boolean systemDark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        boolean dark=getIntent().getBooleanExtra("dark",systemDark);
        setTheme(dark?R.style.HubDark:R.style.HubLight);
        super.onCreate(state);
        ui=new HubUi(this,dark);
        LinearLayout root=ui.column();
        root.setPadding(ui.dp(8),0,ui.dp(8),0);
        root.setBackgroundColor(ui.background);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(ui.dp(8)+bars.left,bars.top,ui.dp(8)+bars.right,
                        Math.max(bars.bottom,insets.getInsets(WindowInsets.Type.ime()).bottom));
            }
            return insets;
        });
        LinearLayout toolbar=ui.row();
        toolbar.addView(ui.iconButton("back","Back",0,ui.text,this::finish),lp(44,48));
        TextView heading=ui.strong("Pi terminal",18);
        toolbar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        toolbar.addView(ui.iconButton("plus","New SSH connection",0,ui.accent,this::connectDialog),lp(48,48));
        toolbar.addView(ui.pill("Saved",false,this::savedConnections),lp(-2,-2));
        toolbar.addView(ui.pill("Sessions",false,this::sessions),lp(-2,-2));
        root.addView(toolbar);
        status=ui.label("Disconnected",13,ui.muted);
        status.setPadding(ui.dp(8),ui.dp(4),0,ui.dp(7));
        root.addView(status);
        web=new WebView(this);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                if("file".equals(request.getUrl().getScheme()) && request.getUrl().getPath()!=null &&
                        request.getUrl().getPath().startsWith("/android_asset/terminal/")) return null;
                return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
            }
        });
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBlockNetworkLoads(true);
        web.addJavascriptInterface(new Bridge(),"NativeTerminal");
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        web.setBackgroundColor(ui.background);
        web.loadUrl("file:///android_asset/terminal/index.html"+(dark?"":"#light"));
        LinearLayout commandBar=ui.row();
        EditText line=field("SSH command","",false);
        line.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        commandBar.addView(line,new LinearLayout.LayoutParams(0,ui.dp(44),1));
        Runnable enterLine=()->{
            Connection connection=selected;
            if(connection==null||connection.closed||connection.input==null){
                toast("No connected SSH session.");
                return;
            }
            String command=line.getText().toString();
            if(control){
                if(command.length()!=1 || command.charAt(0)<64 || command.charAt(0)>127){toast("Enter one control key, such as X or C.");return;}
                send(command,true);
            }else send(command+"\r",false);
            line.setText("");
            android.view.inputmethod.InputMethodManager keyboard=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(keyboard!=null)keyboard.hideSoftInputFromWindow(line.getWindowToken(),0);
            line.clearFocus();
        };
        line.setOnEditorActionListener((field,action,event)->{
            if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEND &&
                    (event==null||event.getKeyCode()!=android.view.KeyEvent.KEYCODE_ENTER))return false;
            if(event==null||event.getAction()==android.view.KeyEvent.ACTION_UP)enterLine.run();
            return true;
        });
        commandBar.addView(ui.pill("Run",false,enterLine));
        root.addView(commandBar);
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout keys=ui.row();
        addKey(keys,"Esc","\u001b"); addKey(keys,"Tab","\t"); addKey(keys,"Enter","\r");
        keys.addView(ui.pill("Ctrl",false,()->{control=!control; toast(control?"Ctrl is armed":"Ctrl released");}));
        keys.addView(ui.pill("Ctrl+C",false,()->{control=false;send("\u0003",false);}));
        keys.addView(ui.pill("Ctrl+X",false,()->{control=false;send("\u0018",false);}));
        keys.addView(ui.pill("Ctrl+O",false,()->{control=false;send("\u000f",false);}));
        addKey(keys,"↑","\u001b[A"); addKey(keys,"↓","\u001b[B"); addKey(keys,"←","\u001b[D"); addKey(keys,"→","\u001b[C");
        keys.addView(ui.pill("Copy",false,()->clipboard().setPrimaryClip(ClipData.newPlainText("Terminal selection",selection))));
        keys.addView(ui.pill("Paste",false,()->{
            if(clipboard().hasPrimaryClip()){
                ClipData data=clipboard().getPrimaryClip();
                if(data!=null && ready) web.evaluateJavascript("terminal.paste("+JSONObject.quote(
                        data.getItemAt(0).coerceToText(this).toString())+")",null);
            }
        }));
        keys.addView(ui.pill("Tools",false,this::tools));
        keys.addView(ui.pill("Authorize paired SSH",false,()->pairedSsh(true)));
        scroll.addView(keys);
        root.addView(scroll);
        setContentView(root);
        if(state==null&&getIntent().getBooleanExtra("connectDefault",false))root.post(this::connectDefaultProfile);
    }

    private LinearLayout.LayoutParams lp(int width,int height){
        return new LinearLayout.LayoutParams(width<0?width:ui.dp(width),height<0?height:ui.dp(height));
    }
    private ClipboardManager clipboard(){return getSystemService(ClipboardManager.class);}
    private void toast(String text){android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_LONG).show();}
    private void addKey(LinearLayout bar,String label,String key){bar.addView(ui.pill(label,false,()->send(key,false)));}

    @Override protected void onDestroy(){
        for(Connection connection:connections.values()) connection.close();
        writes.shutdownNow();io.shutdownNow();
        web.removeJavascriptInterface("NativeTerminal");web.destroy();
        super.onDestroy();
    }

    private EditText field(String hint,String value,boolean secret){
        EditText input=new EditText(this);
        input.setHint(hint); input.setText(value);
        input.setTextSize(15); input.setTextColor(ui.text); input.setHintTextColor(ui.muted);
        input.setInputType(InputType.TYPE_CLASS_TEXT|(secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:0));
        input.setSingleLine(true);
        return input;
    }

    private void connectDefaultProfile() {
        String origin=getIntent().getStringExtra("origin");
        if(origin==null)return;
        String host=URI.create(origin).getHost();
        ArrayList<JSONObject> matches=new ArrayList<>();
        for(String entry:getPreferences(0).getStringSet("ssh_profiles",java.util.Collections.emptySet())){
            try {
                JSONObject profile=new JSONObject(entry);
                if(profile.optString("host").equalsIgnoreCase(host))matches.add(profile);
            } catch(org.json.JSONException ignored) { /* Skip unreadable records. */ }
        }
        if(matches.size()==1){
            JSONObject profile=matches.get(0);
            int port=profile.optInt("port",22);
            if(!getPreferences(0).getString(pinKey(host,port),"").isEmpty())
                connectSaved(profile.optString("host"),port,profile.optString("user"));
            else savedConnections();
        }else if(matches.size()>1)savedConnections();
        else pairedSsh(false);
    }

    private void pairedSsh(boolean register){
        String origin=getIntent().getStringExtra("origin");
        if(origin==null || HubClient.deviceCredential.apply(origin).isEmpty()){
            if(register)toast("Pair this phone with the Pi first.");
            return;
        }
        io.execute(()->{
            try{
                String host=URI.create(origin).getHost();
                String scope="paired-ssh:"+origin;
                android.content.SharedPreferences preferences=getPreferences(0);
                String encrypted=preferences.getString(scope,"");
                JSONObject key=encrypted.isEmpty()?null:new JSONObject(openCredential(encrypted,scope));
                if(key==null && register){
                    com.jcraft.jsch.KeyPair pair=com.jcraft.jsch.KeyPair.genKeyPair(new JSch(),com.jcraft.jsch.KeyPair.RSA,3072);
                    try{
                        java.io.ByteArrayOutputStream privateKey=new java.io.ByteArrayOutputStream();
                        java.io.ByteArrayOutputStream publicKey=new java.io.ByteArrayOutputStream();
                        pair.writePrivateKey(privateKey);
                        pair.writePublicKey(publicKey,"");
                        String[] fields=publicKey.toString(StandardCharsets.US_ASCII.name()).trim().split("\\s+");
                        key=new JSONObject().put("pem",privateKey.toString(StandardCharsets.US_ASCII.name()))
                                .put("public_key",fields[0]+" "+fields[1]);
                        if(!preferences.edit().putString(scope,sealCredential(key.toString(),scope)).commit())
                            throw new java.io.IOException("Could not save the device SSH key.");
                    }finally{pair.dispose();}
                }
                if(key==null)return;
                JSONObject response=HubClient.request(origin,"/api/device/ssh",register?"POST":"GET",
                        register?new JSONObject().put("public_key",key.getString("public_key")):null);
                String state=response.getString("status");
                if(state.equals("authorized")){
                    String account=response.getString("account"), fingerprint=response.getString("fingerprint");
                    if(!fingerprint.matches("SHA256:[A-Za-z0-9+/]{43}"))
                        throw new java.io.IOException("The Pi returned an invalid SSH host fingerprint.");
                    String previous=preferences.getString(pinKey(host,22),"");
                    if(!previous.isEmpty()&&!previous.equals(fingerprint))
                        throw new java.io.IOException("The paired SSH fingerprint differs from your saved host key.");
                    String pem=key.getString("pem");
                    runOnUiThread(()->{
                        if(!isDestroyed()&&selected==null)begin(host,22,account,fingerprint,"",pem,false,false,true);
                    });
                }else if(state.equals("pending")){
                    String id=response.getString("device");
                    if(!id.matches("[0-9a-f]{32}"))throw new java.io.IOException("Invalid pairing reference.");
                    runOnUiThread(()->{
                        if(isDestroyed())return;
                        new AlertDialog.Builder(this).setTitle("Authorize this phone for SSH")
                                .setMessage("Run this command from the DualMesh directory as your Pi SSH account:\n\n./.venv/bin/python pairing.py authorize-ssh "+id)
                                .setPositiveButton("Check authorization",(dialog,which)->pairedSsh(false))
                                .setNegativeButton("Later",null).show();
                    });
                }else if(register)runOnUiThread(()->toast("The Pi did not register the SSH key."));
            }catch(Exception error){
                if(register)runOnUiThread(()->{if(!isDestroyed())toast(error.getMessage()==null?"SSH authorization failed.":error.getMessage());});
            }
        });
    }

    private void savedConnections() {
        LinearLayout connectionsList=ui.column();
        connectionsList.setPadding(ui.dp(12),0,ui.dp(12),0);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(connectionsList);
        android.app.Dialog page=ui.managementPage("Saved SSH connections",scroll);
        HubPresentation presentation=new HubPresentation(ui);
        for(String entry:getPreferences(0).getStringSet("ssh_profiles",java.util.Collections.emptySet())){
            try{
                JSONObject profile=new JSONObject(entry);
                String host=profile.getString("host"), account=profile.getString("user");
                int port=profile.getInt("port");
                connectionsList.addView(presentation.listEntry("tower",account+"@"+host,"SSH · Port "+port,
                        "","",0,()->{page.dismiss();connectSaved(host,port,account);}));
            }catch(org.json.JSONException ignored){ /* An unreadable profile cannot be opened. */ }
        }
        if(connectionsList.getChildCount()==0)connectionsList.addView(ui.label("No saved SSH connections",14,ui.muted));
        connectionsList.addView(ui.pill("New SSH connection",true,()->{page.dismiss();connectDialog();}));
    }

    private void connectSaved(String host,int port,String account) {
        String key=credentialKey(host,Integer.toString(port),account);
        Runnable connect=()->{
            try{
                String sealed=getPreferences(0).getString(key,"");
                if(sealed.isEmpty()){toast("No saved credential for this account.");return;}
                JSONObject secret=new JSONObject(openCredential(sealed,key));
                String pinned=getPreferences(0).getString(pinKey(host,port),"");
                begin(host,port,account,pinned,secret.optString("password"),secret.optString("pem"),false,false);
            }catch(Exception error){toast("Could not unlock saved credentials.");}
        };
        if(getPreferences(0).getBoolean(key+":auth",false))authenticate(connect);
        else connect.run();
    }

    private void connectDialog(){
        String origin=getIntent().getStringExtra("origin");
        String host=origin==null?"":URI.create(origin).getHost();
        ScrollView scroll=new ScrollView(this);
        LinearLayout content=ui.column(); content.setPadding(ui.dp(20),0,ui.dp(20),ui.dp(8)); scroll.addView(content);
        EditText endpoint=field("Host",host,false), port=field("Port","22",false), user=field("Username","pi",false);
        EditText fingerprint=field("Trusted SSH fingerprint (SHA256:…)",
                getPreferences(0).getString(pinKey(host,22),getPreferences(0).getString("host:"+host,"")),false);
        EditText password=field("Password or private-key passphrase","",true);
        EditText pem=field("Optional OpenSSH private key","",true);
        pem.setSingleLine(false); pem.setMaxLines(3);
        Switch remember=new Switch(this); remember.setText("Save credentials on this device");
        for(EditText value:new EditText[]{endpoint,port,user,fingerprint,password,pem}) content.addView(value);
        content.addView(remember);
        content.addView(ui.pill("Generate a device SSH key",false,()->generateDeviceKey(pem,remember)));
        Switch biometric=new Switch(this);biometric.setText("Require device authentication for saved credentials");
        biometric.setVisibility(android.os.Build.VERSION.SDK_INT>=30?View.VISIBLE:View.GONE);
        content.addView(biometric);
        content.addView(ui.pill("Forget trusted host key",false,()->{
            String hostname=endpoint.getText().toString().trim();
            try{
                int number=Integer.parseInt(port.getText().toString().trim());
                if(hostname.isEmpty()||number<1||number>65535){toast("Enter a host and valid port.");return;}
                new AlertDialog.Builder(this).setTitle("Forget "+hostname+":"+number+"?")
                        .setMessage("The next SSH connection will require a new fingerprint check.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Forget",(prompt,which)->{
                            forgetHostKey(hostname,number);
                            fingerprint.setText("");
                            toast("Trusted host key removed.");
                        }).show();
            }catch(NumberFormatException invalid){toast("Enter a valid port.");}
        }));
        content.addView(ui.label("Verify the host fingerprint on the Pi before connecting.",13,ui.muted));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("SSH connection").setView(scroll)
                .setNegativeButton("Cancel",null).setNeutralButton("Load saved",null).setPositiveButton("Connect",null).create();
        dialog.setOnShowListener(ignored->{
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view->{
                ArrayList<JSONObject> profiles=new ArrayList<>();
                ArrayList<String> labels=new ArrayList<>();
                for(String profile:getPreferences(0).getStringSet("ssh_profiles",java.util.Collections.emptySet())){
                    try {
                        JSONObject saved=new JSONObject(profile);
                        profiles.add(saved);
                        labels.add(saved.getString("user")+"@"+saved.getString("host")+":"+saved.getInt("port"));
                    }catch(org.json.JSONException invalidProfile){}
                }
                Runnable unlock=()->loadCredential(endpoint,port,user,password,pem);
                if(profiles.isEmpty()){unlock.run();return;}
                new AlertDialog.Builder(this).setTitle("Saved SSH profiles")
                    .setItems(labels.toArray(new String[0]),(picker,index)->{
                        JSONObject saved=profiles.get(index);
                        endpoint.setText(saved.optString("host"));port.setText(saved.optString("port"));
                        user.setText(saved.optString("user"));fingerprint.setText(saved.optString("fingerprint"));
                        remember.setChecked(true);
                        String key=credentialKey(saved.optString("host"),saved.optString("port"),saved.optString("user"));
                        biometric.setChecked(getPreferences(0).getBoolean(key+":auth",false));
                        unlock.run();
                    }).setNeutralButton("Current account", (picker,index)->unlock.run())
                    .setNegativeButton("Cancel",null).show();
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setContentDescription("Connect");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
                String hostname=endpoint.getText().toString().trim(), account=user.getText().toString().trim();
                String trusted=fingerprint.getText().toString().trim(), pass=password.getText().toString(), privateKey=pem.getText().toString();
                try {
                    int number=Integer.parseInt(port.getText().toString().trim());
                    if(trusted.isEmpty())trusted=getPreferences(0).getString(pinKey(hostname,number),"");
                    if(!hostname.matches("[a-zA-Z0-9.:%_-]{1,253}")||!account.matches("[A-Za-z0-9_.-]{1,64}")
                       ||number<1||number>65535||(!trusted.isEmpty()&&!trusted.matches("SHA256:[a-zA-Z0-9+/]{43}"))
                       ||pass.isEmpty()&&privateKey.isEmpty()){
                       toast("Enter the host and credentials. Use a SHA256 fingerprint if you already verified one.");return;
                    }
                    dialog.dismiss();
                    begin(hostname,number,account,trusted,pass,privateKey,remember.isChecked(),biometric.isChecked());
                }catch(NumberFormatException error){port.setError("Use port 1–65535");}
            });
        });
        dialog.show();
    }

    private void generateDeviceKey(EditText field,Switch remember){
        toast("Generating a new device key…");
        io.execute(()->{
            com.jcraft.jsch.KeyPair key=null;
            try{
                key=com.jcraft.jsch.KeyPair.genKeyPair(new JSch(),com.jcraft.jsch.KeyPair.RSA,3072);
                java.io.ByteArrayOutputStream privateBytes=new java.io.ByteArrayOutputStream();
                java.io.ByteArrayOutputStream publicBytes=new java.io.ByteArrayOutputStream();
                key.writePrivateKey(privateBytes);
                key.writePublicKey(publicBytes,"dualmesh-android");
                String privateKey=privateBytes.toString(StandardCharsets.US_ASCII.name());
                String publicKey=publicBytes.toString(StandardCharsets.US_ASCII.name()).trim();
                runOnUiThread(()->{
                    if(isDestroyed()||!field.isAttachedToWindow())return;
                    field.setText(privateKey);
                    remember.setChecked(true);
                    LinearLayout body=ui.column();
                    ScrollView scroll=new ScrollView(this);
                    scroll.addView(body);
                    body.setPadding(ui.dp(12),ui.dp(12),ui.dp(12),ui.dp(12));
                    body.addView(ui.label("Add this public key to the authorized_keys file of your existing Pi account. Then connect and verify the Pi host fingerprint.",14,ui.text));
                    TextView display=ui.label(publicKey,12,ui.muted);
                    display.setTextIsSelectable(true);
                    body.addView(display);
                    body.addView(ui.pill("Copy public key",true,()->clipboard().setPrimaryClip(
                            ClipData.newPlainText("DualMesh SSH public key",publicKey))));
                    ui.managementPage("Authorize your SSH key",scroll);
                });
            }catch(Exception error){runOnUiThread(()->toast("Could not generate an SSH key."));}
            finally{if(key!=null)key.dispose();}
        });
    }

    private void loadCredential(EditText endpoint,EditText port,EditText user,EditText password,EditText pem){
        String key=credentialKey(endpoint.getText().toString().trim(),port.getText().toString().trim(),user.getText().toString().trim());
        password.setText("");pem.setText("");
        Runnable unlock=()->{
            try {
                String value=getPreferences(0).getString(key,"");
                if(value.isEmpty()){toast("No saved credential for this account.");return;}
                JSONObject data=new JSONObject(openCredential(value,key));
                password.setText(data.optString("password"));pem.setText(data.optString("pem"));
            }catch(Exception error){toast("Could not unlock saved credentials.");}
        };
        if(getPreferences(0).getBoolean(key+":auth",false))authenticate(unlock);
        else unlock.run();
    }

    private void authenticate(Runnable action){
        if(android.os.Build.VERSION.SDK_INT<30){toast("Device authentication is unavailable on this Android version.");return;}
        int methods=android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG |
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        android.hardware.biometrics.BiometricManager manager=getSystemService(android.hardware.biometrics.BiometricManager.class);
        if(manager==null||manager.canAuthenticate(methods)!=android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS){
            toast("Set up device authentication in Android settings first.");return;
        }
        new android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle("Unlock SSH credentials")
                .setAllowedAuthenticators(methods).build().authenticate(new android.os.CancellationSignal(),
                getMainExecutor(),new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
            @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result){
                if(!isDestroyed())action.run();
            }
            @Override public void onAuthenticationError(int code,CharSequence error){if(!isDestroyed())toast(error.toString());}
        });
    }

    private String credentialKey(String host,String port,String user){return "ssh:"+user+"@"+host+":"+port;}
    private SecretKey secret() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    private String sealCredential(String value,String scope) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,secret());
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(
                cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    private String openCredential(String value,String scope) throws Exception {
        String[] fields=value.split(":",2);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,Base64.decode(fields[0],Base64.NO_WRAP)));
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(fields[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }

    private static String pinKey(String host,int port){return "ssh_host:"+host+":"+port;}

    private void confirmFirstHost(Connection probe,String host,int port,String user,String observed,String password,
                                  String pem,boolean remember,boolean requireAuth){
        if(isDestroyed()||selected!=probe)return;
        probe.close();
        connections.values().remove(probe);
        select(null);
        new AlertDialog.Builder(this).setTitle("Verify SSH host key")
                .setMessage(host+":"+port+" presents "+observed+"\n\nCompare it with ssh-keygen -lf on the Pi before trusting it.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Fingerprint verified",(dialog,which)->
                        begin(host,port,user,observed,password,pem,remember,requireAuth)).show();
    }

    private void begin(String host,int port,String user,String fingerprint,String password,String pem,boolean remember,boolean requireAuth){
        begin(host,port,user,fingerprint,password,pem,remember,requireAuth,false);
    }

    private void begin(String host,int port,String user,String fingerprint,String password,String pem,boolean remember,boolean requireAuth,boolean paired){
        if(connections.size()>=5){toast("Close a session before opening another.");return;}
        Connection connection=new Connection(user+"@"+host+":"+port);
        connections.put(java.util.UUID.randomUUID().toString(),connection);
        select(connection);
        status.setText("Connecting to "+connection.name);
        io.execute(()->{
            Fingerprint pin=new Fingerprint(fingerprint);
            try {
                JSch client=new JSch();client.setHostKeyRepository(pin);
                if(!pem.isEmpty())client.addIdentity("DualMesh",pem.getBytes(StandardCharsets.UTF_8),null,
                        password.isEmpty()?null:password.getBytes(StandardCharsets.UTF_8));
                Session session=client.getSession(user,host,port);
                connection.session=session;
                session.setConfig("StrictHostKeyChecking","yes");
                if(paired)session.setConfig("server_host_key","rsa-sha2-512,rsa-sha2-256");
                // Prefer CTR with encrypt-then-MAC for interoperability with SSH servers.
                String cipherPreference="aes256-ctr,aes128-ctr,aes256-gcm@openssh.com,aes128-gcm@openssh.com,chacha20-poly1305@openssh.com";
                String macPreference="hmac-sha2-512-etm@openssh.com,hmac-sha2-256-etm@openssh.com";
                session.setConfig("cipher.c2s",cipherPreference);
                session.setConfig("cipher.s2c",cipherPreference);
                session.setConfig("mac.c2s",macPreference);
                session.setConfig("mac.s2c",macPreference);
                session.setConfig("PreferredAuthentications",pem.isEmpty()?"password":"publickey");
                if(pem.isEmpty())session.setPassword(password);
                session.setServerAliveInterval(15000);
                session.setServerAliveCountMax(2);
                session.connect(10000);
                if(connection.closed){session.disconnect();return;}
                ChannelShell shell=(ChannelShell)session.openChannel("shell");
                connection.shell=shell;shell.setPtyType("xterm-256color",cols,rows,0,0);
                shell.setOutputStream(new OutputStream(){
                    @Override public void write(int value){write(new byte[]{(byte)value},0,1);}
                    @Override public void write(byte[] source,int offset,int count){
                        byte[] part=Arrays.copyOfRange(source,offset,offset+count);
                        runOnUiThread(()->output(connection,part));
                    }
                });
                shell.connect(10000);
                connection.input=shell.getOutputStream();
                if(connection.closed){shell.disconnect();session.disconnect();return;}
                if(remember){
                    try{
                        String key=credentialKey(host,Integer.toString(port),user);
                        String data=new JSONObject().put("password",password).put("pem",pem).toString();
                        saveProfile(host,port,user,fingerprint,key,sealCredential(data,key),requireAuth);
                    }catch(Exception ignored){runOnUiThread(()->toast("Connection opened. Credential could not be saved."));}
                }
                getPreferences(0).edit().putString(pinKey(host,port),fingerprint).apply();
                runOnUiThread(()->{if(selected==connection)status.setText(connection.name);});
                while(!connection.closed && session.isConnected() && !shell.isClosed()){
                    Thread.sleep(300);
                }
            }catch(Exception error){
                if(fingerprint.isEmpty()&&pin.seen!=null){
                    String observed=pin.seen;
                    runOnUiThread(()->confirmFirstHost(connection,host,port,user,observed,password,pem,remember,requireAuth));
                    return;
                }
                String reason=pin.seen!=null&&!pin.seen.equals(fingerprint) ?
                        "Host key differs. Observed "+pin.seen+" · verify on the Pi before trusting it." :
                        "SSH connection or authentication failed.";
                runOnUiThread(()->{if(!isDestroyed()&&selected==connection)toast(reason);});
            }finally{
                connection.close();
                runOnUiThread(()->{if(!isDestroyed()&&selected==connection)status.setText("Disconnected · "+connection.name);});
            }
        });
    }

    private synchronized void forgetHostKey(String host,int port){
        android.content.SharedPreferences preferences=getPreferences(0);
        java.util.Set<String> updated=new java.util.HashSet<>();
        for(String stored:preferences.getStringSet("ssh_profiles",java.util.Collections.emptySet())){
            try{
                JSONObject profile=new JSONObject(stored);
                if(host.equalsIgnoreCase(profile.optString("host"))&&port==profile.optInt("port")){
                    profile.remove("fingerprint");
                    stored=profile.toString();
                }
            }catch(org.json.JSONException ignored){ /* Keep any user profile we cannot parse. */ }
            updated.add(stored);
        }
        android.content.SharedPreferences.Editor editor=preferences.edit().remove(pinKey(host,port)).putStringSet("ssh_profiles",updated);
        if(port==22)editor.remove("host:"+host);
        editor.apply();
    }

    private synchronized void saveProfile(String host,int port,String user,String fingerprint,String key,String sealed,
                                          boolean requireAuth) throws org.json.JSONException{
        android.content.SharedPreferences preferences=getPreferences(0);
        java.util.Set<String> profiles=new java.util.HashSet<>(preferences.getStringSet("ssh_profiles",java.util.Collections.emptySet()));
        profiles.removeIf(entry->{
            try {
                JSONObject prior=new JSONObject(entry);
                return key.equals(credentialKey(prior.optString("host"),prior.optString("port"),prior.optString("user")));
            }catch(org.json.JSONException ignored){return true;}
        });
        profiles.add(new JSONObject().put("host",host).put("port",port).put("user",user).put("fingerprint",fingerprint).toString());
        preferences.edit().putStringSet("ssh_profiles",profiles).putString(key,sealed).putBoolean(key+":auth",requireAuth).apply();
    }

    private void sessions(){
        Connection[] all=connections.values().toArray(new Connection[0]);
        if(all.length==0){connectDialog();return;}
        String[] labels=Arrays.stream(all).map(item->item.name+(item.closed?" · Disconnected":"")).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("SSH sessions").setItems(labels,(dialog,index)->select(all[index]))
                .setNegativeButton("Done",null).setNeutralButton("Close current",(dialog,id)->{
                    if(selected!=null){selected.close();connections.values().remove(selected);select(null);}
                }).show();
    }
    private void select(Connection connection){
        if(selected!=connection){
            control=false;
            selection="";
        }
        selected=connection;
        resizeSession(connection,cols,rows);
        status.setText(connection==null?"Disconnected":connection.name+(connection.closed?" · Disconnected":""));
        if(ready) {
            web.evaluateJavascript("terminal.reset()",null);
            if(connection!=null) deliver(connection.history);
        }
    }
    private void output(Connection connection,byte[] bytes){
        if(isDestroyed())return;
        byte[] history=connection.history;
        int added=Math.min(bytes.length,65536);
        int keep=Math.min(history.length,65536-added);
        byte[] joined=new byte[keep+added];
        System.arraycopy(history,history.length-keep,joined,0,keep);
        System.arraycopy(bytes,bytes.length-added,joined,keep,added);
        connection.history=joined;
        if(selected==connection)deliver(bytes);
    }
    private void deliver(byte[] bytes){
        if(ready&&bytes.length>0)web.evaluateJavascript("appendOutput("+JSONObject.quote(Base64.encodeToString(bytes,Base64.NO_WRAP))+")",null);
    }
    private void send(String value,boolean fromKey){
        Connection connection=selected;
        if(connection==null||connection.closed||connection.input==null){
            toast("No connected SSH session. Open Sessions to reconnect.");
            return;
        }
        if(fromKey&&control){
            control=false;
            if(value.length()==1 && value.charAt(0)>=64&&value.charAt(0)<=127)value=String.valueOf((char)(value.charAt(0)&31));
        }
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        writes.execute(()->{
            try{connection.input.write(bytes);connection.input.flush();}
            catch(java.io.IOException error){
                connection.close();
                runOnUiThread(()->{if(!isDestroyed()&&selected==connection){
                    status.setText("Disconnected · "+connection.name);toast("SSH input could not be sent.");
                }});
            }
        });
    }
    private void tools(){
        String[] labels={"Service status","Live logs","System resources","USB devices","Network status","Backup database","Restart services","Reboot Pi","Verify latest Pi update","Apply latest Pi update","Command history / favorites"};
        String[] commands={"systemctl status dualmesh.service dualmesh-dashboard.service --no-pager",
            "journalctl -f -u dualmesh.service -u dualmesh-dashboard.service","uptime; top -bn1 | head -n 4; free -h; df -h /home/pi; cat /sys/class/thermal/thermal_zone0/temp",
            "lsusb; ls -l /dev/serial/by-id","ip -brief addr; ip route",
            "python3 -c 'import sqlite3,time; src=sqlite3.connect(\"file:/home/pi/dualmesh/dualmesh.db?mode=ro\",uri=True); dst=sqlite3.connect(\"dualmesh-backup-\"+str(time.time_ns())+\".db\"); src.backup(dst)'",
            "sudo systemctl restart dualmesh.service dualmesh-dashboard.service","sudo systemctl reboot",
            "python3 /home/pi/dualmesh/release_update.py --check",
            "sudo python3 /home/pi/dualmesh/release_update.py --apply"};
        new AlertDialog.Builder(this).setTitle("Pi management").setItems(labels,(dialog,index)->{
            if(selected==null||selected.closed){toast("Open an authenticated SSH session first.");return;}
            if(index==commands.length){
                showCommandHistory();
                return;
            }
            Runnable queue=()->{commandHistory.add(commands[index]);send(commands[index]+"\r",false);};
            if(index==6||index==7||index==9)new AlertDialog.Builder(this).setTitle(labels[index]+"?")
                    .setMessage("This can interrupt the Pi and both networks. Confirm the SSH prompt when required.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Continue",(confirm,which)->queue.run()).show();
            else queue.run();
        }).show();
    }
    private void showCommandHistory(){
        java.util.Set<String> stored=getPreferences(0).getStringSet("favorites",java.util.Collections.emptySet());
        ArrayList<String> choices=new ArrayList<>(stored);
        for(String command:commandHistory)if(!choices.contains(command))choices.add(command);
        if(choices.isEmpty()){toast("Run a management shortcut to add it to history.");return;}
        new AlertDialog.Builder(this).setTitle("Shortcut history and favorites").setItems(choices.toArray(new String[0]),(dialog,index)->{
            String command=choices.get(index);
            new AlertDialog.Builder(this).setTitle("SSH shortcut").setMessage(command).setNegativeButton("Cancel",null)
                .setNeutralButton(stored.contains(command)?"Unfavorite":"Favorite",(view,id)->{
                    java.util.Set<String> copy=new java.util.HashSet<>(stored);
                    if(!copy.remove(command))copy.add(command);
                    getPreferences(0).edit().putStringSet("favorites",copy).apply();
                }).setPositiveButton("Insert for review",(view,id)->send(command,false)).show();
        }).setNegativeButton("Done",null).show();
    }
    private final class Bridge{
        @JavascriptInterface public void input(String text){runOnUiThread(()->{if(!isDestroyed())send(text,true);});}
        @JavascriptInterface public void selection(String text){runOnUiThread(()->selection=text);}
        @JavascriptInterface public void ready(){runOnUiThread(()->{if(!isDestroyed()){ready=true;if(selected!=null)deliver(selected.history);}});}
        @JavascriptInterface public void resize(int width,int height){runOnUiThread(()->{
            int columns=Math.max(20,Math.min(300,width)), lines=Math.max(5,Math.min(150,height));
            if(cols==columns&&rows==lines)return;
            cols=columns;rows=lines;
            resizeSession(selected,columns,lines);
        });}
    }

    private void resizeSession(Connection connection,int columns,int lines){
        if(connection!=null&&connection.input!=null&&!connection.closed){
            writes.execute(()->{
                if(!connection.closed)connection.shell.setPtySize(columns,lines,0,0);
            });
        }
    }

    static final class Fingerprint implements HostKeyRepository{
        private final String expected;
        volatile String seen;
        Fingerprint(String expected){this.expected=expected;}
        static String of(byte[] key) throws Exception{
            return "SHA256:"+Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(key),Base64.NO_WRAP|Base64.NO_PADDING);
        }
        @Override public int check(String host,byte[] key){
            try{seen=of(key);return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),seen.getBytes(StandardCharsets.US_ASCII))?OK:CHANGED;}
            catch(Exception error){return CHANGED;}
        }
        @Override public void add(HostKey key, UserInfo info){}
        @Override public void remove(String host,String type){}
        @Override public void remove(String host,String type,byte[] key){}
        @Override public String getKnownHostsRepositoryID(){return "DualMesh pinned host";}
        @Override public HostKey[] getHostKey(){return new HostKey[0];}
        @Override public HostKey[] getHostKey(String host,String type){return new HostKey[0];}
    }
    private static final class Connection{
        final String name;
        volatile boolean closed;
        volatile Session session;
        volatile ChannelShell shell;
        volatile OutputStream input;
        byte[] history=new byte[0];
        Connection(String name){this.name=name;}
        void close(){closed=true;if(shell!=null)shell.disconnect();if(session!=null)session.disconnect();}
    }
}
