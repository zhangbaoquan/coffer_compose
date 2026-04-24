import mediapipe as mp
from mediapipe.tasks.python.genai.converter import converter_factory
from mediapipe.tasks.python.genai.converter import ConversionConfig

loader = converter_factory.create_ckpt_loader(
    'safetensors',
    ckpt_path='/Users/zhangbaoquan/Downloads/gemma-4-transformers-gemma-4-e2b-it-v1',
    is_quantized=False,
    is_symmetric=True,
    backend='cpu',
    attention_quant_bits=8,
    feedforward_quant_bits=8,
    embedding_quant_bits=8,
    special_model='GEMMA_2B',
)
actions_list = loader.load_to_actions()
for actions in actions_list:
    for a in actions:
        if a.quantize_axis is not None:
            if a.quantize_bits not in [4, 8]:
                print(f"Layer {a.target_name} has invalid quantize_bits: {a.quantize_bits}")
print("Done")
