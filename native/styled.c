#include <jni.h>
#include <android/bitmap.h>
#include <stdint.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#include <libavfilter/avfilter.h>
#include <libavfilter/buffersrc.h>
#include <libavfilter/buffersink.h>
#include <libavutil/frame.h>
#include <libavutil/opt.h>
#include <libavutil/pixfmt.h>
#include <libavformat/avformat.h>
#include <libavutil/bprint.h>

typedef struct {
 AVFilterGraph *graph;
 AVFilterContext *src,*sink;
 AVFrame *blank,*out;
 int w,h;
} Styled;
static void dispose(Styled*s){if(!s)return;av_frame_free(&s->blank);av_frame_free(&s->out);avfilter_graph_free(&s->graph);free(s);}
static jlong failure(JNIEnv*env,int e){char msg[AV_ERROR_MAX_STRING_SIZE];av_strerror(e,msg,sizeof msg);jclass cls=(*env)->FindClass(env,"java/io/IOException");if(cls)(*env)->ThrowNew(env,cls,msg);return 0;}
JNIEXPORT jlong JNICALL Java_org_kudopixel_ffmpegdiagnostic_StyledSubtitleView_nativeOpen(JNIEnv*env,jclass cls,jstring file,jstring fonts,jint stream,jint w,jint h,jint originalW,jint originalH){
 const char*p=(*env)->GetStringUTFChars(env,file,NULL),*dir=(*env)->GetStringUTFChars(env,fonts,NULL);
 Styled*s=calloc(1,sizeof *s);int e=AVERROR(ENOMEM);if(!s)goto end;
 s->w=w;s->h=h;s->graph=avfilter_graph_alloc();s->blank=av_frame_alloc();s->out=av_frame_alloc();if(!s->graph||!s->blank||!s->out)goto end;s->graph->nb_threads=1;
 char args[256];snprintf(args,sizeof args,"video_size=%dx%d:pix_fmt=%d:time_base=1/1000:pixel_aspect=1/1",w,h,AV_PIX_FMT_RGBA);
 if((e=avfilter_graph_create_filter(&s->src,avfilter_get_by_name("buffer"),"input",args,NULL,s->graph))<0)goto end;
 const AVFilter*f=avfilter_get_by_name("subtitles");if(!f){e=AVERROR_FILTER_NOT_FOUND;goto end;}
 AVFilterContext*sub=avfilter_graph_alloc_filter(s->graph,f,"styled");if(!sub){e=AVERROR(ENOMEM);goto end;}
 if((e=av_opt_set(sub,"filename",p,AV_OPT_SEARCH_CHILDREN))<0)goto end;
 if(dir&&*dir&&(e=av_opt_set(sub,"fontsdir",dir,AV_OPT_SEARCH_CHILDREN))<0)goto end;
 if((e=av_opt_set_int(sub,"alpha",1,AV_OPT_SEARCH_CHILDREN))<0)goto end;
 if(stream>=0&&(e=av_opt_set_int(sub,"stream_index",stream,AV_OPT_SEARCH_CHILDREN))<0)goto end;
 if(originalW>0&&originalH>0){snprintf(args,sizeof args,"%dx%d",originalW,originalH);if((e=av_opt_set(sub,"original_size",args,AV_OPT_SEARCH_CHILDREN))<0)goto end;}
 if((e=avfilter_init_str(sub,NULL))<0)goto end;
 if((e=avfilter_graph_create_filter(&s->sink,avfilter_get_by_name("buffersink"),"output",NULL,NULL,s->graph))<0)goto end;
 if((e=avfilter_link(s->src,0,sub,0))<0||(e=avfilter_link(sub,0,s->sink,0))<0||(e=avfilter_graph_config(s->graph,NULL))<0)goto end;
 s->blank->format=AV_PIX_FMT_RGBA;s->blank->width=w;s->blank->height=h;
 if((e=av_frame_get_buffer(s->blank,32))<0)goto end;
 end:(*env)->ReleaseStringUTFChars(env,file,p);(*env)->ReleaseStringUTFChars(env,fonts,dir);
 if(e<0){dispose(s);return failure(env,e);}return (jlong)(intptr_t)s;
}
JNIEXPORT jint JNICALL Java_org_kudopixel_ffmpegdiagnostic_StyledSubtitleView_nativeRender(JNIEnv*env,jclass cls,jlong handle,jlong ms,jobject bitmap){
 Styled*s=(Styled*)(intptr_t)handle;if(!s)return AVERROR(EINVAL);int e=av_frame_make_writable(s->blank);if(e<0)return e;
 for(int y=0;y<s->h;y++)memset(s->blank->data[0]+y*s->blank->linesize[0],0,s->w*4);
 s->blank->pts=ms;
 if((e=av_buffersrc_add_frame_flags(s->src,s->blank,AV_BUFFERSRC_FLAG_KEEP_REF))<0)return e;
 av_frame_unref(s->out);if((e=av_buffersink_get_frame(s->sink,s->out))<0)return e;
 if(s->out->format!=AV_PIX_FMT_RGBA)return AVERROR(EINVAL);
 AndroidBitmapInfo info;void*ptr=NULL;
 if(AndroidBitmap_getInfo(env,bitmap,&info)!=ANDROID_BITMAP_RESULT_SUCCESS||info.width!=s->w||info.height!=s->h||info.format!=ANDROID_BITMAP_FORMAT_RGBA_8888)return AVERROR(EINVAL);
 if(AndroidBitmap_lockPixels(env,bitmap,&ptr)!=ANDROID_BITMAP_RESULT_SUCCESS)return AVERROR(EIO);
 // FFmpeg blends color against transparent black, producing premultiplied RGBA.
 // Clamp channels to alpha to maintain Android's premultiplied bitmap invariant.
 for(int y=0;y<s->h;y++){uint8_t*d=(uint8_t*)ptr+y*info.stride;const uint8_t*src=s->out->data[0]+y*s->out->linesize[0];for(int x=0;x<s->w;x++){int a=src[4*x+3];for(int k=0;k<3;k++){int v=src[4*x+k];d[4*x+k]=v>a?a:v;}d[4*x+3]=a;}}
 AndroidBitmap_unlockPixels(env,bitmap);return 0;
}
JNIEXPORT void JNICALL Java_org_kudopixel_ffmpegdiagnostic_StyledSubtitleView_nativeClose(JNIEnv*env,jclass cls,jlong handle){dispose((Styled*)(intptr_t)handle);}
JNIEXPORT jstring JNICALL Java_org_kudopixel_ffmpegdiagnostic_StyledSubtitleView_nativeTracks(JNIEnv*env,jclass cls,jstring file){
 const char*p=(*env)->GetStringUTFChars(env,file,NULL);AVFormatContext*f=NULL;AVDictionary*d=NULL;av_dict_set(&d,"protocol_whitelist","file,crypto,data",0);int e=avformat_open_input(&f,p,NULL,&d);av_dict_free(&d);AVBPrint b;av_bprint_init(&b,256,AV_BPRINT_SIZE_UNLIMITED);av_bprintf(&b,"[");
 if(e>=0){int ordinal=0,count=0;for(unsigned i=0;i<f->nb_streams;i++){AVStream*s=f->streams[i];if(s->codecpar->codec_type!=AVMEDIA_TYPE_SUBTITLE)continue;int n=ordinal++;if(s->codecpar->codec_id!=AV_CODEC_ID_ASS&&s->codecpar->codec_id!=AV_CODEC_ID_SSA)continue;if(count++)av_bprintf(&b,",");av_bprintf(&b,"{\"ordinal\":%d,\"index\":%u}",n,i);}}
 av_bprintf(&b,"]");avformat_close_input(&f);(*env)->ReleaseStringUTFChars(env,file,p);jstring result=(*env)->NewStringUTF(env,b.str);av_bprint_finalize(&b,NULL);return result;
}
