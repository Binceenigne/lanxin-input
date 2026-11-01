export type DemoTiming={active:boolean;startedAt:number;durationMs:number}
/** Native and WebView clocks share epoch milliseconds; only a known dwell is timed. */
export function demoTiming(timing:DemoTiming,now:number){
 const duration=Number.isFinite(timing.durationMs)?Math.max(0,timing.durationMs):0
 const started=Number.isFinite(timing.startedAt)?timing.startedAt:0
 const timed=timing.active&&duration>0&&started>0
 const elapsed=timed?Math.max(0,now-started):0
 return {timed,progress:timed?Math.min(1,elapsed/duration):0,remaining:timed?Math.max(0,Math.ceil((duration-elapsed)/1000)):0}
}
