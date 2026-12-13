/** 状态与模型的展示名映射：后端返回英文枚举，界面不直接暴露。 */

export function stateLabel(state?: string | null): string {
  switch (state) {
    case 'SUBMITTING':
      return '提交中'
    case 'SUBMIT_UNKNOWN':
      return '提交待确认'
    case 'RUNNING':
      return '生成中'
    case 'SUCCEEDED':
      return '已完成'
    case 'FAILED':
      return '已失败'
    case 'CANCELLED':
      return '已取消'
    case 'INTERRUPTED':
      return '需平台核对'
    default:
      return '尚未生成'
  }
}

export function stateTone(state?: string | null): 'ok' | 'err' | 'warn' | '' {
  if (state === 'SUCCEEDED') return 'ok'
  if (state === 'FAILED') return 'err'
  if (state === 'INTERRUPTED') return 'warn'
  if (state === 'CANCELLED') return 'warn'
  if (state === 'RUNNING' || state === 'SUBMITTING' || state === 'SUBMIT_UNKNOWN') return 'warn'
  return ''
}

export function modelLabel(modelId: string): string {
  const map: Record<string, string> = {
    'deepseek-v4-1-flash-261017': 'DeepSeek V4.1 Flash',
    'doubao-seed-2-1-lite-260915': '豆包 Seed 2.1 Lite',
    'qwen-image-2512-v1': '通义千问 图像 2512',
    'doubao-seedream-5-0-flash-260915': 'Seedream 5.0 Flash',
    'seedance-2-0-mini': 'Seedance 2.0 Mini',
    'doubao-seed-tts-3.0': '豆包 TTS 3.0'
  }
  return map[modelId] || modelId
}

export function points(mp?: string | number | null): string {
  if (mp === null || mp === undefined || mp === '') return '-'
  return (Number(mp) / 1000).toFixed(3)
}

export function mediaLabel(mediaType: string): string {
  if (mediaType === 'image') return '图片'
  if (mediaType === 'video') return '视频'
  return mediaType
}
