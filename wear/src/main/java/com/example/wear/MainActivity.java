package com.example.wear;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends ComponentActivity implements SensorEventListener {

    private static final String TAG = "sungjin";
    private static final String TIMESTAMP_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS";
    private static final long SEND_INTERVAL_MS = 1000; // 1초마다 데이터 전송

    private SensorManager sensorManager;
    private Sensor accelerometer, gyroscope, gameRotationVector;
    private MessageClient messageClient;

    private Button startButton, stopButton, pauseButton, resumeButton;
    private LinearLayout measuringButtonsLayout;
    private TextView accelText, gyroText, rotText;
    private SimpleDateFormat sdf;

    // --- 데이터 버퍼링 및 주기적 전송을 위한 변수 ---
    private final Handler dataSendHandler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> sensorDataBuffer = new ArrayList<>();
    private boolean isMeasuring = false;

    private final Runnable dataSendRunnable = new Runnable() {
        @Override
        public void run() {
            if (isMeasuring) {
                sendDataBuffer();
                dataSendHandler.postDelayed(this, SEND_INTERVAL_MS); // 1초 후에 다시 실행
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // UI 초기화
        startButton = findViewById(R.id.startButton);
        stopButton = findViewById(R.id.stopButton);
        pauseButton = findViewById(R.id.pauseButton);
        resumeButton = findViewById(R.id.resumeButton);
        measuringButtonsLayout = findViewById(R.id.measuringButtonsLayout);
        accelText = findViewById(R.id.accel_text);
        gyroText = findViewById(R.id.gyro_text);
        rotText = findViewById(R.id.rot_text);

        messageClient = Wearable.getMessageClient(this);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        gameRotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        sdf = new SimpleDateFormat(TIMESTAMP_FORMAT, Locale.KOREA);

        setupClickListeners();
    }

    private void setupClickListeners() {
        // 측정 시작
        startButton.setOnClickListener(v -> {
            updateUiToMeasuring();
            isMeasuring = true;
            sendMessageToPhone("/start-activity", null);
            registerSensorListeners();
            dataSendHandler.post(dataSendRunnable);
            Log.d(TAG, "측정 시작됨.");
        });

        // 측정 종료
        stopButton.setOnClickListener(v -> {
            updateUiToIdle();
            isMeasuring = false;
            dataSendHandler.removeCallbacks(dataSendRunnable);
            sendDataBuffer(); // 남은 데이터 전송
            sendMessageToPhone("/stop-activity", null);
            sensorManager.unregisterListener(this);
            Log.d(TAG, "측정 종료됨.");
        });

        // 일시정지
        pauseButton.setOnClickListener(v-> {
            updateUiToPaused();
            isMeasuring = false; // 데이터 전송 핸들러 중지
            dataSendHandler.removeCallbacks(dataSendRunnable);
            sensorManager.unregisterListener(this); // 센서 측정 중지
            sendMessageToPhone("/pause-activity", null);
            Log.d(TAG, "측정 일시정지됨.");
        });

        // 다시시작
        resumeButton.setOnClickListener(v -> {
            updateUiToMeasuring(); // UI를 측정중 상태로 복귀
            isMeasuring = true; // 데이터 전송 핸들러 재개
            registerSensorListeners(); // 센서 측정 재개
            dataSendHandler.post(dataSendRunnable);
            sendMessageToPhone("/resume-activity", null);
            Log.d(TAG, "측정 다시시작됨.");
        });
    }

    // --- UI 상태 관리 메소드 ---
    private void updateUiToIdle() {
        startButton.setVisibility(View.VISIBLE);
        measuringButtonsLayout.setVisibility(View.GONE);
    }

    private void updateUiToMeasuring() {
        startButton.setVisibility(View.GONE);
        measuringButtonsLayout.setVisibility(View.VISIBLE);
        pauseButton.setVisibility(View.VISIBLE);
        resumeButton.setVisibility(View.GONE);
    }

    private void updateUiToPaused() {
        startButton.setVisibility(View.GONE);
        measuringButtonsLayout.setVisibility(View.VISIBLE);
        pauseButton.setVisibility(View.GONE);
        resumeButton.setVisibility(View.VISIBLE);
    }

    private void registerSensorListeners() {
        sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME);
        sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME);
        sensorManager.registerListener(this, gameRotationVector, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        String displayValue;
        switch (event.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER:
                displayValue = String.format(Locale.US, "%.3f, %.3f, %.3f", event.values[0], event.values[1], event.values[2]);
                accelText.setText(displayValue);
                break;
            case Sensor.TYPE_GYROSCOPE:
                displayValue = String.format(Locale.US, "%.3f, %.3f, %.3f", event.values[0], event.values[1], event.values[2]);
                gyroText.setText(displayValue);
                break;
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
                displayValue = String.format(Locale.US, "%.3f, %.3f, %.3f", event.values[0], event.values[1], event.values[2]);
                rotText.setText(displayValue);
                break;
        }

        String formattedTimestamp = sdf.format(new Date());
        String sensorData;
        switch (event.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER:
                sensorData = formattedTimestamp + ",ACCEL," + String.format(Locale.US, "%.3f,%.3f,%.3f", event.values[0], event.values[1], event.values[2]) + ",";
                break;
            case Sensor.TYPE_GYROSCOPE:
                sensorData = formattedTimestamp + ",GYRO," + String.format(Locale.US, "%.3f,%.3f,%.3f", event.values[0], event.values[1], event.values[2]) + ",";
                break;
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
                sensorData = formattedTimestamp + ",ROTATION," + String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", event.values[0], event.values[1], event.values[2], event.values.length > 3 ? event.values[3] : 0.0f);
                break;
            default:
                return;
        }

        synchronized (sensorDataBuffer) {
            sensorDataBuffer.add(sensorData);
        }
    }

    private void sendDataBuffer() {
        ArrayList<String> bufferCopy;
        synchronized (sensorDataBuffer) {
            if (sensorDataBuffer.isEmpty()) return;
            bufferCopy = new ArrayList<>(sensorDataBuffer);
            sensorDataBuffer.clear();
        }
        String payload = String.join("\n", bufferCopy);
        sendMessageToPhone("/sensor-data-chunk", payload.getBytes(StandardCharsets.UTF_8));
    }

    private void sendMessageToPhone(String path, byte[] data) {
        Task<List<Node>> connectedNodes = Wearable.getNodeClient(this).getConnectedNodes();
        connectedNodes.addOnSuccessListener(nodes -> {
            for (Node node : nodes) {
                messageClient.sendMessage(node.getId(), path, data);
            }
        });
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    protected void onPause() {
        super.onPause();
        isMeasuring = false;
        sensorManager.unregisterListener(this);
        dataSendHandler.removeCallbacks(dataSendRunnable);
    }
}

