package com.example.badminton;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "sungjin";
    private static final String FILENAME_FORMAT = "yyyy-MM-dd-HH-mm-ss-SSS";
    private static final String FOLDER_NAME_FORMAT = "yyyy-MM-dd-HH-mm-ss";
    private final String[] REQUIRED_PERMISSIONS = new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO};

    private PreviewView previewView;
    private TextView statusText;
    private View blackoutView; // 검은 화면을 위한 뷰
    private ExecutorService cameraExecutor;

    private VideoCapture<Recorder> videoCapture;
    private Recording currentRecording;
    private BroadcastReceiver messageReceiver;

    private BufferedWriter accelCsvWriter, gyroCsvWriter, rotCsvWriter;
    private String currentSessionFolderName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        previewView = findViewById(R.id.previewView);
        statusText = findViewById(R.id.statusText);
        blackoutView = findViewById(R.id.blackoutView); // 뷰 초기화
        cameraExecutor = Executors.newSingleThreadExecutor();

        if (allPermissionsGranted()) {
            startCamera();
        } else {
            requestPermissionsLauncher.launch(REQUIRED_PERMISSIONS);
        }

        messageReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (action == null) return;

                switch (action) {
                    case "com.example.myapp.START_CAMERA":
                        startVideoRecording();
                        startCsvLogging();
                        break;
                    case "com.example.myapp.STOP_CAMERA":
                        stopVideoRecording();
                        stopCsvLogging();
                        break;
                    case "com.example.myapp.PAUSE_CAMERA":
                        pauseVideoRecording();
                        break;
                    case "com.example.myapp.RESUME_CAMERA":
                        resumeVideoRecording();
                        break;
                    case "com.example.myapp.SENSOR_DATA_CHUNK":
                        String dataChunk = intent.getStringExtra("data_chunk");
                        if (dataChunk != null) {
                            for (String dataLine : dataChunk.split("\n")) {
                                appendDataToCsv(dataLine);
                            }
                        }
                        break;
                }
            }
        };
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                QualitySelector qualitySelector = QualitySelector.from(Quality.UHD);
                Recorder recorder = new Recorder.Builder().setQualitySelector(qualitySelector).build();
                videoCapture = VideoCapture.withOutput(recorder);
                CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;
                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, videoCapture);
                Log.d(TAG, "카메라 초기화 및 바인딩 성공.");
            } catch (Exception e) {
                Log.e(TAG, "카메라 초기화 실패.", e);
                Toast.makeText(this, "카메라를 시작할 수 없습니다.", Toast.LENGTH_SHORT).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void startVideoRecording() {
        if (videoCapture == null) return;
        String name = new SimpleDateFormat(FILENAME_FORMAT, Locale.KOREA).format(System.currentTimeMillis());
        ContentValues contentValues = new ContentValues();
        contentValues.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        contentValues.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        contentValues.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/BadmintonApp");

        MediaStoreOutputOptions outputOptions = new MediaStoreOutputOptions.Builder(
                getContentResolver(), MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                .setContentValues(contentValues)
                .build();

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;

        currentRecording = videoCapture.getOutput().prepareRecording(this, outputOptions)
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(this), recordEvent -> {
                    if (recordEvent instanceof VideoRecordEvent.Start) {
                        setRecordingState(true); // 녹화 시작 상태 설정
                        Toast.makeText(this, "녹화를 시작합니다.", Toast.LENGTH_SHORT).show();
                    } else if (recordEvent instanceof VideoRecordEvent.Finalize) {
                        VideoRecordEvent.Finalize finalizeEvent = (VideoRecordEvent.Finalize) recordEvent;
                        if (!finalizeEvent.hasError()) {
                            Toast.makeText(this, "영상 저장 완료", Toast.LENGTH_LONG).show();
                        } else {
                            Log.e(TAG, "영상 저장 오류: " + finalizeEvent.getError());
                        }
                        currentRecording = null;
                        // 녹화가 최종적으로 끝나면 화면을 원래대로 돌림
                        setRecordingState(false);
                    }
                });
    }

    private void stopVideoRecording() {
        if (currentRecording != null) {
            currentRecording.stop();
            currentRecording = null;
        }
    }

    private void pauseVideoRecording() {
        if (currentRecording != null) {
            currentRecording.pause();
            setRecordingState(false); // 일시정지 시 화면을 다시 보여줌
            statusText.setText("일시정지됨");
            Log.d(TAG, "녹화가 일시정지 되었습니다.");
        }
    }

    private void resumeVideoRecording() {
        if (currentRecording != null) {
            currentRecording.resume();
            setRecordingState(true); // 다시시작 시 화면을 다시 검게 만듬
            Log.d(TAG, "녹화를 다시 시작합니다.");
        }
    }

    /**
     * 녹화 상태에 따라 화면을 제어하는 메소드
     * @param isRecording 녹화 중이면 true, 아니면 false
     */
    private void setRecordingState(boolean isRecording) {
        if (isRecording) {
            // 녹화 시작: 화면을 검게 만들고, 꺼지지 않게 함
            blackoutView.setVisibility(View.VISIBLE);
            statusText.setText("녹화 중...");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            // 녹화 종료/일시정지: 화면을 다시 보여주고, 화면 꺼짐 방지 해제
            blackoutView.setVisibility(View.GONE);
            statusText.setText("대기 중");
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    // --- CSV 로깅 관련 메소드 ---
    private void startCsvLogging() {
        currentSessionFolderName = new SimpleDateFormat(FOLDER_NAME_FORMAT, Locale.KOREA).format(new Date());
        try {
            accelCsvWriter = createCsvWriter("accel_data.csv", currentSessionFolderName);
            gyroCsvWriter = createCsvWriter("gyro_data.csv", currentSessionFolderName);
            rotCsvWriter = createCsvWriter("rotation_data.csv", currentSessionFolderName);
            accelCsvWriter.write("timestamp,x,y,z\n");
            gyroCsvWriter.write("timestamp,x,y,z\n");
            rotCsvWriter.write("timestamp,x,y,z,w\n");
            Log.d(TAG, "모든 CSV 파일 생성 및 헤더 작성 완료. 폴더: " + currentSessionFolderName);
        } catch (IOException e) {
            Log.e(TAG, "CSV 파일 생성 중 오류 발생", e);
            Toast.makeText(this, "CSV 파일 생성 실패", Toast.LENGTH_SHORT).show();
        }
    }

    private BufferedWriter createCsvWriter(String fileName, String folderName) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.Files.FileColumns.MIME_TYPE, "text/csv");
        values.put(MediaStore.Files.FileColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/BadmintonApp/" + folderName);
        Uri uri = getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
        if (uri != null) {
            OutputStream outputStream = getContentResolver().openOutputStream(uri);
            return new BufferedWriter(new OutputStreamWriter(outputStream));
        }
        throw new IOException("MediaStore를 통해 파일을 생성할 수 없습니다.");
    }

    private void appendDataToCsv(String dataLine) {
        if (dataLine == null || dataLine.isEmpty()) return;
        String[] parts = dataLine.split(",", 3);
        if (parts.length < 3) return;
        String timestamp = parts[0];
        String sensorType = parts[1];
        String values = parts[2];
        String lineToWrite = timestamp + "," + values;
        try {
            switch(sensorType) {
                case "ACCEL":
                    if(accelCsvWriter != null) accelCsvWriter.write(lineToWrite + "\n");
                    break;
                case "GYRO":
                    if(gyroCsvWriter != null) gyroCsvWriter.write(lineToWrite + "\n");
                    break;
                case "ROTATION":
                    if(rotCsvWriter != null) rotCsvWriter.write(lineToWrite + "\n");
                    break;
            }
        } catch (IOException e) {
            Log.e(TAG, sensorType + " CSV 파일 쓰기 오류", e);
        }
    }

    private void stopCsvLogging() {
        closeWriter(accelCsvWriter, "ACCEL");
        closeWriter(gyroCsvWriter, "GYRO");
        closeWriter(rotCsvWriter, "ROTATION");
        accelCsvWriter = null;
        gyroCsvWriter = null;
        rotCsvWriter = null;
        currentSessionFolderName = null;
        Toast.makeText(this, "CSV 파일 저장을 종료합니다.", Toast.LENGTH_SHORT).show();
    }

    private void closeWriter(BufferedWriter writer, String writerName) {
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
                Log.d(TAG, writerName + " CSV 파일 저장 및 종료 완료.");
            } catch (IOException e) {
                Log.e(TAG, writerName + " CSV 파일 닫기 오류", e);
            }
        }
    }

    // --- 권한 관련 메소드 ---
    private boolean allPermissionsGranted() {
        for (String permission : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private final ActivityResultLauncher<String[]> requestPermissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Boolean.TRUE.equals(result.get(Manifest.permission.CAMERA)) && Boolean.TRUE.equals(result.get(Manifest.permission.RECORD_AUDIO))) {
                    startCamera();
                } else {
                    Toast.makeText(this, "카메라 및 오디오 권한이 필요합니다.", Toast.LENGTH_LONG).show();
                    finish();
                }
            });

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter();
        filter.addAction("com.example.myapp.START_CAMERA");
        filter.addAction("com.example.myapp.STOP_CAMERA");
        filter.addAction("com.example.myapp.PAUSE_CAMERA");
        filter.addAction("com.example.myapp.RESUME_CAMERA");
        filter.addAction("com.example.myapp.SENSOR_DATA_CHUNK");
        LocalBroadcastManager.getInstance(this).registerReceiver(messageReceiver, filter);
    }

    @Override
    protected void onStop() {
        super.onStop();
        LocalBroadcastManager.getInstance(this).unregisterReceiver(messageReceiver);
        stopCsvLogging();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
    }
}

