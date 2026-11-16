#pragma once

#define SERIAL_TX  43
#define SERIAL_RX  44
#define LED_STATUS LED_BUILTIN

static const int FRAME_W = 160;
static const int FRAME_H = 120; 

struct opticalTrackerConfig {
    int GRID_COLS = 5;                         // feature grid: one candidate point per cell
    int GRID_ROWS = 4;                         //
    int MAX_FEATURES = GRID_COLS * GRID_ROWS;  // 20
    int CELL_MARGIN = 4;                       // px border inside each cell to avoid edges
    int LK_WINDOW = 3;                         // half-window size -> (2*LK_WINDOW+1)^2 patch
    int LK_ITERATIONS = 3;                     // refinement iterations per point
    int SEARCH_RADIUS = 6;                     // px, around the gyro-predicted location
    int MIN_GRADIENT = 40;
    int MIN_POINTS = 5;
    float OUTLIER_KEEP_FRACTION = 0.7f;        // keep best 70% after first fit
    float FOCAL_PX = 119.0f;
    float CX = FRAME_W / 2.0f;
    float CY = FRAME_H / 2.0f;    
};

struct RotationEstimate
{
    bool valid;
    float dtheta_x; // radians, small-angle delta-rotation about camera X
    float dtheta_y; // radians, about camera Y
    float dtheta_z; // radians, about camera Z (optical axis / roll)
    float dt_seconds;
    int inlier_count;
    float residual_rms; // normalized image units
};

struct FeaturePoint
{
    float x, y;                 // sub-pixel location in previous frame
    float pred_x, pred_y;       // gyro-predicted location in current frame
    float tracked_x, tracked_y; // LK-refined location in current frame
    bool track_ok;
    float residual; // filled in during rotation fit
};

inline const float DEG2RAD = PI / 180;
FeaturePoint* features = nullptr;
int numFeatures = 0;

class SharedReader {
public: 
     SharedReader(HardwareSerial& s)
        : serial(s), index(0), length(32), serialMutex(xSemaphoreCreateMutex())
    {
        buffer = new String[length]();
    }

    ~SharedReader() {
        delete[] buffer;
    }

    String read(int &i) {        
        if (xSemaphoreTake(serialMutex, pdMS_TO_TICKS(100)) != pdTRUE) {
            return "";
        }

        String value;
        if(i == -1)
            i = index;

        if(i == index) {
            value = serial.readStringUntil('\n');
            if(value.length() == 0) {
                xSemaphoreGive(serialMutex);
                return value;
            }


            buffer[index] = value;
            index = ++index % length;
        }
        
        value = buffer[i];
        i = ++i % length;
        xSemaphoreGive(serialMutex);
        return value;
    }
private:
    int index, length;
    String* buffer;
    HardwareSerial& serial;
    QueueHandle_t serialMutex;
};