package com.example.badminton;

import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.WearableListenerService;

import java.nio.charset.StandardCharsets;

public class WearableMessageListenerService extends WearableListenerService {

    private static final String TAG = "sungjin";

    @Override
    public void onMessageReceived(@NonNull MessageEvent messageEvent) {
        final String path = messageEvent.getPath();
        Intent intent = null;

        // 메시지 경로에 따라 다른 인텐트 생성
        switch (path) {
            case "/start-activity":
                Log.d(TAG, "START 신호 수신");
                intent = new Intent("com.example.myapp.START_CAMERA");
                break;
            case "/stop-activity":
                Log.d(TAG, "STOP 신호 수신");
                intent = new Intent("com.example.myapp.STOP_CAMERA");
                break;
            case "/pause-activity":
                Log.d(TAG, "PAUSE 신호 수신");
                intent = new Intent("com.example.myapp.PAUSE_CAMERA");
                break;
            case "/resume-activity":
                Log.d(TAG, "RESUME 신호 수신");
                intent = new Intent("com.example.myapp.RESUME_CAMERA");
                break;
            case "/sensor-data-chunk":
                // 센서 데이터 묶음은 바이트 배열로 오므로 문자열로 변환
                final String sensorDataChunk = new String(messageEvent.getData(), StandardCharsets.UTF_8);
                intent = new Intent("com.example.myapp.SENSOR_DATA_CHUNK");
                // 인텐트에 데이터를 'extra'로 추가
                intent.putExtra("data_chunk", sensorDataChunk);
                break;
            default:
                Log.w(TAG, "알 수 없는 경로 수신: " + path);
                super.onMessageReceived(messageEvent);
                return;
        }

        // 생성된 인텐트를 LocalBroadcastManager를 통해 MainActivity로 전송
        if(intent != null) {
            LocalBroadcastManager.getInstance(this).sendBroadcast(intent);
        }
    }
}

