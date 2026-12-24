package life.mosaic.tensorllm;

import android.app.Service;
import android.content.Intent;
import android.media.*;
import android.os.*;
import java.io.*;
import java.nio.*;
import java.util.List;

/** Foreground warm CPU G2P/acoustic worker. Synthesizes the requested answer with BlueTTS. */
public final class TtsService extends Service {
    private enum Access { PUBLIC, UNLOCKED_MEMORY, WHATSAPP }
    private volatile boolean busy;
    private BlueVoice voice;private life.mosaic.models.FileSnapshot snapshot;
    private final Messenger incoming=new Messenger(new Handler(Looper.getMainLooper(),msg->{
        if(msg.what==9){android.os.Process.killProcess(android.os.Process.myPid());return true;}
        if(msg.what==1&&!busy&&msg.replyTo!=null){busy=true;Bundle data=new Bundle(msg.getData());Messenger reply=msg.replyTo;new Thread(()->run(reply,data),"mosaic-blue-tts").start();}return true;}));
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=TRIM_MEMORY_RUNNING_CRITICAL)android.os.Process.killProcess(android.os.Process.myPid());}
    @Override public IBinder onBind(Intent intent){return incoming.getBinder();}
    @Override public boolean onUnbind(Intent intent){android.os.Process.killProcess(android.os.Process.myPid());return false;}
    private void run(Messenger reply,Bundle request){
        long start=SystemClock.elapsedRealtime(),synthesisMs=0,playMs=0,g2pMs=0,acousticMs=0;long samples=0;Bundle metrics=new Bundle();
        final Access access=request.getBoolean("private_content",false)?Access.WHATSAPP
                :request.getBoolean("local_memory",false)?Access.UNLOCKED_MEMORY:Access.PUBLIC;
        final boolean diagnostics=access==Access.UNLOCKED_MEMORY && request.getBoolean("voice_diagnostics",false)
                && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0;
        try{
            requirePrivateAccess(access);
            File root=new File(getExternalFilesDir(null),"blue-voice");boolean reused=voice!=null;
            long verifyMs=0,loadMs=0;boolean verificationCached=false;
            if(voice==null){
                life.mosaic.models.WarmMemory.beforeLoad(this);
                File[] files=new File[]{new File(root,"manifest.json"),new File(root,"reply.json"),new File(root,"vocab.json"),new File(root,"renikud.onnx"),new File(root,"duration_predictor_style.onnx"),new File(root,"text_encoder.onnx"),new File(root,"vector_estimator.onnx"),new File(root,"vocoder.onnx")};
                life.mosaic.models.FileSnapshot before=new life.mosaic.models.FileSnapshot(files);
                send(reply,2,"מאמת חבילת BlueTTS…",null);verificationCached=life.mosaic.models.SessionVerification.verify(new File(getFilesDir(),"voice-tts-verification.properties"),request.getString("foreground_session",""),TtsPack.REV+"|"+new java.util.TreeMap<>(TtsPack.PINNED).toString(),files,()->TtsPack.verify(root));before.requireUnchanged();verifyMs=SystemClock.elapsedRealtime()-start;
                long loadStart=SystemClock.elapsedRealtime();send(reply,2,"טוען קול והכנת הגייה מקומית…",null);voice=new BlueVoice(root);loadMs=SystemClock.elapsedRealtime()-loadStart;before.requireUnchanged();snapshot=before;
            }else snapshot.requireUnchanged();
            metrics.putBoolean("engine_reused",reused);metrics.putString("verification_mode",reused?"loaded_engine_metadata":verificationCached?"session_receipt_metadata":"full_sha256");metrics.putLong("verify_ms",verifyMs);metrics.putLong("load_ms",loadMs);metrics.putString("g2p_load_policy",RenikudFrontend.LOAD_POLICY);
            if(request.getBoolean("prepare",false)){if(request.getBoolean("feedback_clips",false)){send(reply,2,"מכין משפטי משוב קולי לשימוש ללא מסך…",null);long cueStart=SystemClock.elapsedRealtime();FeedbackClips.prepare(getFilesDir(),voice);metrics.putLong("feedback_prepare_ms",SystemClock.elapsedRealtime()-cueStart);metrics.putBoolean("feedback_ready",true);}metrics.putString("verification_mode",reused?"loaded_engine_metadata":verificationCached?"session_receipt_metadata":"full_sha256");metrics.putBoolean("prepared",true);life.mosaic.models.WarmMemory.add(this,metrics);busy=false;send(reply,4,"מנוע הקול מוכן",metrics);return;}
            life.mosaic.models.WarmMemory.beforeInference(this);voice.resetNoise();String normalized=VoiceText.normalize(request.getString("answer",""));List<String> chunks=VoiceText.chunks(normalized);
            DiagnosticWave diagnosticWave=diagnostics?new DiagnosticWave(getCacheDir(),voice.rate):null;
            if(diagnostics){Bundle trace=new Bundle();trace.putString("normalized_text",normalized);trace.putInt("chunk_count",chunks.size());send(reply,2,"BlueTTS input",trace);}
                for(int i=0;i<chunks.size();i++){
                    requirePrivateAccess(access);
                    final int chunk=i+1;
                    if(diagnostics){Bundle trace=new Bundle();trace.putInt("chunk_index",chunk);trace.putString("chunk_text",chunks.get(i));send(reply,2,"BlueTTS chunk",trace);}
                    for(String key:new java.util.ArrayList<>(metrics.keySet()))if(key.startsWith("playback_")||key.equals("chunk_playback_ms"))metrics.remove(key);
                    send(reply,2,"מכין הקראה "+chunk+"/"+chunks.size()+"…",null);long phase=SystemClock.elapsedRealtime();float[] audio=voice.synthesize(chunks.get(i), detail -> send(reply,2,detail+" · "+chunk+"/"+chunks.size(),null), ipa -> {
                        if(diagnostics){Bundle trace=new Bundle();trace.putInt("chunk_index",chunk);trace.putString("phonemes",ipa);send(reply,2,"BlueTTS phonemes",trace);}
                    });synthesisMs+=SystemClock.elapsedRealtime()-phase;
                    g2pMs+=voice.lastG2pMs;acousticMs+=voice.lastAcousticMs;metrics.putLong("g2p_ms",g2pMs);metrics.putLong("acoustic_ms",acousticMs);metrics.putLong("synthesis_ms",synthesisMs);metrics.putInt("chunk_index",chunk);metrics.putInt("chunk_count",chunks.size());metrics.putInt("chunk_frames",audio.length);metrics.putInt("sample_rate",voice.rate);
                    requirePrivateAccess(access);
                    if(diagnosticWave!=null){
                        int startFrame=diagnosticWave.append(audio);
                        Bundle trace=new Bundle();
                        trace.putInt("chunk_index",chunk);
                        trace.putInt("wav_start_frame",startFrame);
                        trace.putInt("wav_frames",audio.length);
                        trace.putInt("sample_rate",voice.rate);
                        trace.putString("wav_file",DiagnosticWave.FILE_NAME);
                        send(reply,2,"Generated test audio saved",trace);
                    }
                    Bundle playing=new Bundle(metrics);playing.putBoolean("speech_playback",true);send(reply,2,"מקריא "+(i+1)+"/"+chunks.size()+"…",playing);phase=SystemClock.elapsedRealtime();play(audio,voice.rate,metrics,access,life.mosaic.audio.HeadsetAudio.read(request));playMs+=SystemClock.elapsedRealtime()-phase;samples+=audio.length;metrics.putLong("playback_ms",playMs);send(reply,2,"מקטע קול הושלם",new Bundle(metrics));
                }
                Bundle data=new Bundle(metrics);data.putLong("verify_ms",verifyMs);data.putLong("load_ms",loadMs);data.putLong("synthesis_ms",synthesisMs);data.putLong("g2p_ms",g2pMs);data.putLong("acoustic_ms",acousticMs);data.putLong("playback_ms",playMs);data.putDouble("audio_seconds",samples/(double)voice.rate);if(access==Access.PUBLIC)data.putString("normalized_text",normalized);data.putString("backend","BlueTTS 2.5 + RenikudPlus / CPU / 2 threads");
                android.os.Debug.MemoryInfo memory=new android.os.Debug.MemoryInfo();android.os.Debug.getMemoryInfo(memory);data.putInt("worker_pss_kb",memory.getTotalPss());data.putInt("thermal_status",((PowerManager)getSystemService(POWER_SERVICE)).getCurrentThermalStatus());snapshot.requireUnchanged();life.mosaic.models.WarmMemory.add(this,data);busy=false;send(reply,4,"ההקראה הסתיימה",data);
        }catch(Throwable error){busy=false;metrics.putLong("worker_elapsed_ms",SystemClock.elapsedRealtime()-start);if(diagnostics)metrics.putString("error",android.util.Log.getStackTraceString(error));send(reply,5,access!=Access.PUBLIC?"הקראת המידע הפרטי נעצרה; בדוק פתיחת נעילה והרשאה":error.toString(),metrics);}
    }
    private void requirePrivateAccess(Access access){
        if(access==Access.PUBLIC)return;
        android.app.KeyguardManager keyguard=(android.app.KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        if(keyguard==null||keyguard.isDeviceLocked()||(access==Access.WHATSAPP&&!hasNotificationAccess()))
            throw new IllegalStateException("Private playback access unavailable");
    }
    private boolean hasNotificationAccess() {
        android.app.NotificationManager manager = getSystemService(android.app.NotificationManager.class);
        return manager != null && manager.isNotificationListenerAccessGranted(
                new android.content.ComponentName(this, "life.mosaic.tensorllm.WhatsAppNotificationListener"));
    }
    private void play(float[] audio,int rate,Bundle metrics,Access access,life.mosaic.audio.HeadsetAudio headset)throws Exception{
        long playbackStart=SystemClock.elapsedRealtime();
        int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_FLOAT);if(min<1)throw new IOException("Audio output unavailable");
        AudioTrack track=new AudioTrack.Builder().setAudioAttributes((headset==null?new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build():headset.attributes())).setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()).setBufferSizeInBytes((headset==null?Math.max(min,rate*4):Math.max(min*2,rate/5))).setTransferMode(AudioTrack.MODE_STREAM).build();
        life.mosaic.audio.HeadsetAudio.Playback guard=null;
        try{
            if(headset!=null)guard=headset.guard(getSystemService(AudioManager.class),track);
            final life.mosaic.audio.HeadsetAudio.Playback protectedOutput=guard;
            if(track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("Audio output failed");
            metrics.putInt("playback_capacity_frames",track.getBufferCapacityInFrames());
            PlaybackLoop.play(audio,rate,new PlaybackLoop.Output(){
                public int start(int requested){requirePrivateAccess(access);int actual=track.setStartThresholdInFrames(requested);metrics.putInt("playback_start_threshold_frames",actual);track.play();try{if(protectedOutput!=null)protectedOutput.started();}catch(Exception error){throw new IllegalStateException(error);}if(!metrics.containsKey("first_audio_play_at_ms"))metrics.putLong("first_audio_play_at_ms",System.currentTimeMillis());return actual;}
                public int write(float[] pcm,int offset,int count){requirePrivateAccess(access);try{if(protectedOutput!=null)protectedOutput.check();}catch(Exception error){throw new IllegalStateException(error);}int n=track.write(pcm,offset,count,AudioTrack.WRITE_NON_BLOCKING);metrics.putInt("playback_written_frames",offset+Math.max(0,n));return n;}
                public long head(){requirePrivateAccess(access);try{if(protectedOutput!=null)protectedOutput.check();}catch(Exception error){throw new IllegalStateException(error);}return protectedOutput==null?Integer.toUnsignedLong(track.getPlaybackHeadPosition()):protectedOutput.head();}
            },new PlaybackLoop.Clock(){
                public long now(){return SystemClock.elapsedRealtime();}
                public void pause()throws InterruptedException{Thread.sleep(10);}
            });
        }finally{
            if(guard!=null)guard.close();
            metrics.putLong("chunk_playback_ms",SystemClock.elapsedRealtime()-playbackStart);
            metrics.putLong("playback_head_frames",Integer.toUnsignedLong(track.getPlaybackHeadPosition()));
            metrics.putInt("playback_underruns",track.getUnderrunCount());metrics.putInt("playback_state",track.getPlayState());
            android.media.AudioDeviceInfo device=track.getRoutedDevice();if(device!=null)metrics.putInt("playback_route_type",device.getType());
            android.util.Log.i("MosaicVoicePlayback", "frames="+audio.length+" rate="+rate+" head="+metrics.getLong("playback_head_frames")+" threshold="+metrics.getInt("playback_start_threshold_frames")+" underruns="+metrics.getInt("playback_underruns"));
            try{track.stop();}catch(RuntimeException ignored){}track.release();
        }
    }
    private static void send(Messenger reply,int code,String text,Bundle data){Message msg=Message.obtain(null,code);if(data==null)data=new Bundle();data.putString("text",text);msg.setData(data);try{reply.send(msg);}catch(RemoteException ignored){android.os.Process.killProcess(android.os.Process.myPid());}}
}
