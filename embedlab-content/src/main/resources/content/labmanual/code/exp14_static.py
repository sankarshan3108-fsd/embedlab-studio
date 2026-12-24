import numpy as np
import tensorflow as tf
X_train = np.random.uniform(-1.0, 1.0, (200, 2)).astype(np.float32)
y_train = ((X_train[:, 0]**2 + X_train[:, 1]**2) > 0.5).astype(np.int32)
model = tf.keras.Sequential([
    tf.keras.layers.Input(shape=(2,)),
    tf.keras.layers.Dense(8, activation='relu'),
    tf.keras.layers.Dense(2, activation='softmax')
])
model.compile(optimizer='adam', loss='sparse_categorical_crossentropy')
model.fit(X_train, y_train, epochs=15, verbose=0)
def rep_dataset():
    for i in range(50):
        yield [X_train[i:i+1]]
converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.optimizations = [tf.lite.Optimize.DEFAULT]
converter.representative_dataset = rep_dataset
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
converter.inference_input_type = tf.int8
converter.inference_output_type = tf.int8
tflite_quant = converter.convert()
print(f"Quantized TFLite Model Size: {len(tflite_quant)} bytes")
