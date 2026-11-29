package com.dualmesh.hub;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

final class OfficialUpdates {
    static final String REPO="BlackRabbitMesh/DualMesh-Android";
    static final String RELEASES="https://github.com/"+REPO+"/releases";
    static final String APK="DualMesh-HUB.apk";
    static final String PI="dualmesh-pi-update.tar.gz";
    private static final Pattern TAG=Pattern.compile("dualmesh-hub-build-[1-9][0-9]{0,5}");

    static JSONObject latest() throws Exception{
        byte[] response=read("https://api.github.com/repos/"+REPO+"/releases?per_page=30",2_000_000);
        JSONArray releases=new JSONArray(new String(response,java.nio.charset.StandardCharsets.UTF_8));
        JSONObject latest=null;
        int maximum=0;
        for(int i=0;i<releases.length();i++){
            JSONObject item=releases.optJSONObject(i);
            if(item!=null&&!item.optBoolean("draft")&&build(item.optString("tag_name"))>maximum){
                latest=item;maximum=build(item.optString("tag_name"));
            }
        }
        if(latest==null)throw new java.io.IOException("No official Build releases found");
        return latest;
    }

    static int build(String tag){
        return TAG.matcher(tag).matches()?Integer.parseInt(tag.substring(tag.lastIndexOf('-')+1)):0;
    }
    static String asset(JSONObject release,String filename) throws Exception{
        String tag=release.getString("tag_name");
        if(build(tag)==0)throw new java.io.IOException("Invalid release tag");
        String expected=RELEASES+"/download/"+tag+"/"+filename;
        JSONArray assets=release.getJSONArray("assets");
        for(int i=0;i<assets.length();i++){
            JSONObject item=assets.getJSONObject(i);
            if(filename.equals(item.optString("name"))&&expected.equals(item.optString("browser_download_url")))return expected;
        }
        throw new java.io.IOException("Missing trusted asset: "+filename);
    }
    static String expectedHash(String manifest,String name) throws Exception{
        java.util.regex.Matcher matches=Pattern.compile("(?m)^([a-fA-F0-9]{64}) [ *]"+Pattern.quote(name)+"\r?$").matcher(manifest);
        if(!matches.find())throw new java.io.IOException("Checksum missing");
        String hash=matches.group(1).toLowerCase(java.util.Locale.ROOT);
        if(matches.find())throw new java.io.IOException("Ambiguous checksum");
        return hash;
    }
    static void download(JSONObject release,String filename,File target,LongConsumer progress) throws Exception{
        String checksum=new String(read(asset(release,"SHA256SUMS"),8192),java.nio.charset.StandardCharsets.US_ASCII);
        String expected=expectedHash(checksum,filename);
        HttpsURLConnection connection=open(asset(release,filename));
        File temp=File.createTempFile("dualmesh-", ".download",target.getParentFile());
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(DigestInputStream input=new DigestInputStream(connection.getInputStream(),digest);
                OutputStream output=Files.newOutputStream(temp.toPath())){
                byte[] chunk=new byte[32768];long total=0,last=0;
                for(int size;(size=input.read(chunk))>=0;){
                    total+=size;if(total>80_000_000)throw new java.io.IOException("Update exceeds size limit");
                    output.write(chunk,0,size);
                    if(total-last>=262144){last=total;progress.accept(total);}
                }
            }
            if(!hex(digest.digest()).equals(expected))throw new java.io.IOException("Update checksum mismatch");
            Files.move(temp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }finally{
            connection.disconnect();
            Files.deleteIfExists(temp.toPath());
        }
    }
    static String hex(byte[] bytes){
        StringBuilder result=new StringBuilder();
        for(byte value:bytes)result.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
        return result.toString();
    }
    private static byte[] read(String url,int limit) throws Exception{
        HttpsURLConnection connection=open(url);
        try(InputStream input=connection.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] chunk=new byte[8192];
            for(int size;(size=input.read(chunk))>=0;){
                if(out.size()+size>limit)throw new java.io.IOException("Release metadata exceeds size limit");
                out.write(chunk,0,size);
            }
            return out.toByteArray();
        }finally{connection.disconnect();}
    }
    private static HttpsURLConnection open(String url) throws Exception{
        URI next=URI.create(url);
        for(int attempt=0;attempt<5;attempt++){
            if(!allowed(next))throw new java.io.IOException("Unexpected update server");
            HttpsURLConnection connection=(HttpsURLConnection)next.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);connection.setReadTimeout(12000);
            connection.setRequestProperty("User-Agent","DualMesh-HUB Android updater");
            int status=connection.getResponseCode();
            if(status>=200&&status<300)return connection;
            String location=connection.getHeaderField("Location");
            connection.disconnect();
            if(status<300||status>=400||location==null)throw new java.io.IOException("GitHub HTTP "+status);
            next=next.resolve(location);
        }
        throw new java.io.IOException("Too many update redirects");
    }
    static boolean allowed(URI uri){
        return "https".equals(uri.getScheme())&&uri.getUserInfo()==null&&
                (uri.getPort()==-1||uri.getPort()==443)&&
                java.util.Arrays.asList("github.com","api.github.com","release-assets.githubusercontent.com",
                        "objects.githubusercontent.com").contains(uri.getHost());
    }
}
