#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <stdatomic.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/avutil.h>
#include <libavutil/opt.h>
#include <libavutil/audio_fifo.h>
#include <libavutil/imgutils.h>
#include <libavutil/pixdesc.h>
#include <libavutil/channel_layout.h>
#include <libswscale/swscale.h>
#include <libswresample/swresample.h>

static atomic_int cancelled;
typedef struct {
    JNIEnv *env; jobject owner; jmethodID progress;
    AVFormatContext *in,*out;
    int64_t duration, position;
    int last;
} Job;
typedef struct {
    int index, copy, video;
    AVStream *src,*dst;
    AVCodecContext *dec,*enc;
    struct SwsContext *sws;
    SwrContext *swr;
    AVAudioFifo *fifo;
    int64_t next_pts, last_video_pts;
} Track;
static int interrupt(void *opaque){return atomic_load(&cancelled);}
static void notify(Job *j,int percent){
    if(percent==j->last)return;j->last=percent;
    (*j->env)->CallVoidMethod(j->env,j->owner,j->progress,(jint)percent);
}
static int write_packets(Job*j,Track*t,AVFrame*f){
    int e=avcodec_send_frame(t->enc,f);if(e<0)return e;
    AVPacket*p=av_packet_alloc();if(!p)return AVERROR(ENOMEM);
    while((e=avcodec_receive_packet(t->enc,p))>=0){
        av_packet_rescale_ts(p,t->enc->time_base,t->dst->time_base);p->stream_index=t->dst->index;p->pos=-1;
        e=av_interleaved_write_frame(j->out,p);av_packet_unref(p);if(e<0)break;
    }
    av_packet_free(&p);return e==AVERROR(EAGAIN)||e==AVERROR_EOF?0:e;
}
static enum AVPixelFormat choose_pix(const AVCodec*c){
    const void* cfg=NULL;int n=0;
    if(avcodec_get_supported_config(NULL,c,AV_CODEC_CONFIG_PIX_FORMAT,0,&cfg,&n)>=0&&cfg&&n){
        const enum AVPixelFormat *p=cfg;
        for(int i=0;i<n;i++)if(p[i]==AV_PIX_FMT_YUV420P)return p[i];
        for(int i=0;i<n;i++){const AVPixFmtDescriptor*d=av_pix_fmt_desc_get(p[i]);if(d&&!(d->flags&AV_PIX_FMT_FLAG_HWACCEL))return p[i];}
    }
    return AV_PIX_FMT_YUV420P;
}
static int setup(Job*j,Track*t,int idx,const char*codec,int width,int fps,int quality,int bitrate){
    t->index=idx;t->src=j->in->streams[idx];t->video=t->src->codecpar->codec_type==AVMEDIA_TYPE_VIDEO;t->last_video_pts=AV_NOPTS_VALUE;
    t->dst=avformat_new_stream(j->out,NULL);if(!t->dst)return AVERROR(ENOMEM);
    if(!strcmp(codec,"copy")){
        t->copy=1;int e=avcodec_parameters_copy(t->dst->codecpar,t->src->codecpar);t->dst->codecpar->codec_tag=0;t->dst->time_base=t->src->time_base;return e;
    }
    const AVCodec*d=avcodec_find_decoder(t->src->codecpar->codec_id),*c=avcodec_find_encoder_by_name(codec);
    if(!d||!c)return AVERROR_ENCODER_NOT_FOUND;
    t->dec=avcodec_alloc_context3(d);t->enc=avcodec_alloc_context3(c);if(!t->dec||!t->enc)return AVERROR(ENOMEM);
    int e=avcodec_parameters_to_context(t->dec,t->src->codecpar);if(e<0)return e;
    t->dec->pkt_timebase=t->src->time_base;t->dec->thread_count=2;
    if((e=avcodec_open2(t->dec,d,NULL))<0)return e;
    AVCodecContext*a=t->enc;a->thread_count=2;
    if(t->video){
        if(t->dec->width<=0||t->dec->height<=0)return AVERROR_INVALIDDATA;
        int w=width>0&&width<t->dec->width?width:t->dec->width;
        a->width=w&~1;a->height=(int)((int64_t)t->dec->height*a->width/t->dec->width)&~1;
        if(a->width<2||a->height<2)return AVERROR(EINVAL);
        AVRational rate=fps>0?(AVRational){fps,1}:av_guess_frame_rate(j->in,t->src,NULL);
        if(rate.num<=0||rate.den<=0||av_q2d(rate)>240)rate=(AVRational){30,1};
        a->framerate=rate;a->time_base=av_inv_q(rate);a->pix_fmt=choose_pix(c);
        a->sample_aspect_ratio=t->dec->sample_aspect_ratio.num>0?t->dec->sample_aspect_ratio:(AVRational){1,1};
        if(bitrate>0)a->bit_rate=(int64_t)bitrate*1000;
        if(!strcmp(codec,"libx264")||!strcmp(codec,"libx265")){
            av_opt_set(a->priv_data,"preset","fast",0);if(!bitrate)av_opt_set_int(a->priv_data,"crf",quality,0);
        }else if(!strcmp(codec,"libvpx-vp9")||!strcmp(codec,"libaom-av1")){
            if(!bitrate)av_opt_set_int(a->priv_data,"crf",quality,0);
            av_opt_set_int(a->priv_data,"cpu-used",6,0);
        }else if(!bitrate)a->bit_rate=2000000;
    }else{
        const void*cfg=NULL;int n=0;a->sample_rate=48000;
        if(avcodec_get_supported_config(NULL,c,AV_CODEC_CONFIG_SAMPLE_RATE,0,&cfg,&n)>=0&&cfg&&n){
            const int*r=cfg;a->sample_rate=r[0];for(int i=0;i<n;i++)if(r[i]==48000)a->sample_rate=48000;
        }
        cfg=NULL;n=0;a->sample_fmt=AV_SAMPLE_FMT_FLTP;
        if(avcodec_get_supported_config(NULL,c,AV_CODEC_CONFIG_SAMPLE_FORMAT,0,&cfg,&n)>=0&&cfg&&n)a->sample_fmt=((const enum AVSampleFormat*)cfg)[0];
        av_channel_layout_default(&a->ch_layout,t->dec->ch_layout.nb_channels==1?1:2);
        a->time_base=(AVRational){1,a->sample_rate};a->bit_rate=(int64_t)(bitrate>0?bitrate:128)*1000;
    }
    if(j->out->oformat->flags&AVFMT_GLOBALHEADER)a->flags|=AV_CODEC_FLAG_GLOBAL_HEADER;
    if((e=avcodec_open2(a,c,NULL))<0)return e;
    if((e=avcodec_parameters_from_context(t->dst->codecpar,a))<0)return e;
    t->dst->time_base=a->time_base;
    if(!t->video){
        t->fifo=av_audio_fifo_alloc(a->sample_fmt,a->ch_layout.nb_channels,1);if(!t->fifo)return AVERROR(ENOMEM);
    }
    return 0;
}
static int audio_drain(Job*j,Track*t,int flush){
    int e=0;AVCodecContext*a=t->enc;
    while(av_audio_fifo_size(t->fifo)>0){
        int have=av_audio_fifo_size(t->fifo),n=a->frame_size?a->frame_size:1024;
        if(have<n&&!flush)break;
        if(have<n&&(a->codec->capabilities&(AV_CODEC_CAP_SMALL_LAST_FRAME|AV_CODEC_CAP_VARIABLE_FRAME_SIZE)))n=have;
        AVFrame*f=av_frame_alloc();if(!f)return AVERROR(ENOMEM);
        f->nb_samples=n;f->format=a->sample_fmt;f->sample_rate=a->sample_rate;av_channel_layout_copy(&f->ch_layout,&a->ch_layout);
        e=av_frame_get_buffer(f,0);
        if(e>=0){int take=have<n?have:n;av_samples_set_silence(f->extended_data,0,n,a->ch_layout.nb_channels,a->sample_fmt);
            if(av_audio_fifo_read(t->fifo,(void**)f->extended_data,take)!=take)e=AVERROR(EIO);
            else{f->pts=t->next_pts;t->next_pts+=n;e=write_packets(j,t,f);}}
        av_frame_free(&f);if(e<0)return e;
    }return e;
}
static int audio_convert(Job*j,Track*t,AVFrame*f){
    AVCodecContext*a=t->enc;int e;
    if(!t->swr){
        if(!f)return 0;
        e=swr_alloc_set_opts2(&t->swr,&a->ch_layout,a->sample_fmt,a->sample_rate,&f->ch_layout,f->format,f->sample_rate,0,NULL);
        if(e<0)return e;if((e=swr_init(t->swr))<0)return e;
    }
    int n=swr_get_out_samples(t->swr,f?f->nb_samples:0);if(n<0)return n;if(n==0)return 0;
    AVFrame*out=av_frame_alloc();if(!out)return AVERROR(ENOMEM);
    out->nb_samples=n;out->format=a->sample_fmt;out->sample_rate=a->sample_rate;av_channel_layout_copy(&out->ch_layout,&a->ch_layout);
    if((e=av_frame_get_buffer(out,0))>=0){
        e=swr_convert(t->swr,out->extended_data,n,f?(const uint8_t**)f->extended_data:NULL,f?f->nb_samples:0);
        if(e>0){if(av_audio_fifo_write(t->fifo,(void**)out->extended_data,e)!=e)e=AVERROR(ENOMEM);else e=audio_drain(j,t,0);}
    }av_frame_free(&out);return e<0?e:0;
}
static int video_convert(Job*j,Track*t,AVFrame*f){
    AVCodecContext*a=t->enc;int64_t pts=f->best_effort_timestamp;
    if(pts!=AV_NOPTS_VALUE){
        int64_t origin=t->src->start_time==AV_NOPTS_VALUE?0:t->src->start_time;
        pts=av_rescale_q(pts-origin,t->src->time_base,a->time_base);
        if(pts<0)pts=0;
    }else pts=t->last_video_pts==AV_NOPTS_VALUE?0:t->last_video_pts+1;
    if(t->last_video_pts!=AV_NOPTS_VALUE&&pts<=t->last_video_pts)return 0;
    AVFrame*out=av_frame_alloc();if(!out)return AVERROR(ENOMEM);
    out->format=a->pix_fmt;out->width=a->width;out->height=a->height;out->pts=pts;out->sample_aspect_ratio=a->sample_aspect_ratio;
    int e=av_frame_get_buffer(out,32);
    if(e>=0){
        t->sws=sws_getCachedContext(t->sws,f->width,f->height,f->format,a->width,a->height,a->pix_fmt,SWS_BICUBIC,NULL,NULL,NULL);
        if(!t->sws)e=AVERROR(EINVAL);
        else if(sws_scale(t->sws,(const uint8_t*const*)f->data,f->linesize,0,f->height,out->data,out->linesize)<=0)e=AVERROR(EINVAL);
        else{t->last_video_pts=pts;e=write_packets(j,t,out);}
    }
    av_frame_free(&out);return e;
}
static int decode(Job*j,Track*t,AVPacket*p){
    int e=avcodec_send_packet(t->dec,p);if(e<0)return e;
    AVFrame*f=av_frame_alloc();if(!f)return AVERROR(ENOMEM);
    while((e=avcodec_receive_frame(t->dec,f))>=0){
        if(atomic_load(&cancelled)){e=AVERROR_EXIT;break;}
        e=t->video?video_convert(j,t,f):audio_convert(j,t,f);av_frame_unref(f);if(e<0)break;
    }
    av_frame_free(&f);return e==AVERROR(EAGAIN)||e==AVERROR_EOF?0:e;
}
static void release(Track*t){
    avcodec_free_context(&t->dec);avcodec_free_context(&t->enc);sws_freeContext(t->sws);swr_free(&t->swr);if(t->fifo)av_audio_fifo_free(t->fifo);
}
JNIEXPORT void JNICALL Java_org_kudopixel_ffmpegdiagnostic_MediaActivity_nativeCancel(JNIEnv*env,jclass c){atomic_store(&cancelled,1);}
JNIEXPORT void JNICALL Java_org_kudopixel_ffmpegdiagnostic_MediaActivity_nativeReset(JNIEnv*env,jclass c){atomic_store(&cancelled,0);}
JNIEXPORT jstring JNICALL Java_org_kudopixel_ffmpegdiagnostic_MediaActivity_nativeConvert(JNIEnv*env,jobject self,jstring input,jstring output,jstring fmt,jstring video,jstring audio,jint width,jint fps,jint quality,jint vb,jint ab){
    const char*ip=(*env)->GetStringUTFChars(env,input,NULL),*op=(*env)->GetStringUTFChars(env,output,NULL),*format=(*env)->GetStringUTFChars(env,fmt,NULL),*vc=(*env)->GetStringUTFChars(env,video,NULL),*ac=(*env)->GetStringUTFChars(env,audio,NULL);
    Job j={.env=env,.owner=self,.last=-1};Track tracks[2]={{0}};int count=0,e=AVERROR(ENOMEM);const char*stage="Open input";AVPacket*p=NULL;
    jclass cls=(*env)->GetObjectClass(env,self);j.progress=(*env)->GetMethodID(env,cls,"onNativeProgress","(I)V");
    j.in=avformat_alloc_context();if(!j.in)goto end;j.in->interrupt_callback=(AVIOInterruptCB){interrupt,NULL};
    if((e=avformat_open_input(&j.in,ip,NULL,NULL))<0)goto end;
    stage="Read streams";if((e=avformat_find_stream_info(j.in,NULL))<0)goto end;j.duration=j.in->duration;
    stage="Create output";if((e=avformat_alloc_output_context2(&j.out,NULL,format,op))<0||!j.out)goto end;
    j.out->interrupt_callback=(AVIOInterruptCB){interrupt,NULL};
    for(int k=0;k<2;k++){
        const char*codec=k?ac:vc;if(!strcmp(codec,"none"))continue;
        int idx=av_find_best_stream(j.in,k?AVMEDIA_TYPE_AUDIO:AVMEDIA_TYPE_VIDEO,-1,-1,NULL,0);
        if(idx<0)continue;
        if(!k&&(j.in->streams[idx]->disposition&AV_DISPOSITION_ATTACHED_PIC))continue;
        stage=k?"Configure audio":"Configure video";
        Track*t=&tracks[count++];if((e=setup(&j,t,idx,codec,width,fps,quality,k?ab:vb))<0)goto end;
    }
    if(!count){e=AVERROR_STREAM_NOT_FOUND;stage="Select streams";goto end;}
    stage="Open output";if(!(j.out->oformat->flags&AVFMT_NOFILE)&&(e=avio_open(&j.out->pb,op,AVIO_FLAG_WRITE))<0)goto end;
    stage="Write header";if((e=avformat_write_header(j.out,NULL))<0)goto end;
    p=av_packet_alloc();if(!p){e=AVERROR(ENOMEM);goto end;}
    stage="Process streams";
    while((e=av_read_frame(j.in,p))>=0){
        if(atomic_load(&cancelled)){e=AVERROR_EXIT;goto end;}
        for(int k=0;k<count;k++){Track*t=&tracks[k];if(p->stream_index!=t->index)continue;
            int64_t ts=p->pts==AV_NOPTS_VALUE?p->dts:p->pts;if(ts!=AV_NOPTS_VALUE&&j.duration>0){
                int64_t pos=av_rescale_q(ts,t->src->time_base,AV_TIME_BASE_Q);if(j.in->start_time!=AV_NOPTS_VALUE)pos-=j.in->start_time;
                if(pos>j.position)j.position=pos;int percent=(int)(100.0*j.position/j.duration);if(percent>98)percent=98;if(percent>=0)notify(&j,percent);
            }
            if(t->copy){av_packet_rescale_ts(p,t->src->time_base,t->dst->time_base);p->stream_index=t->dst->index;p->pos=-1;e=av_interleaved_write_frame(j.out,p);}
            else e=decode(&j,t,p);if(e<0)goto end;break;
        }av_packet_unref(p);
    }
    if(e!=AVERROR_EOF)goto end;
    stage="Flush encoders";for(int k=0;k<count;k++){Track*t=&tracks[k];if(t->copy)continue;
        if((e=decode(&j,t,NULL))<0)goto end;
        if(!t->video){if((e=audio_convert(&j,t,NULL))<0||(e=audio_drain(&j,t,1))<0)goto end;}
        if((e=write_packets(&j,t,NULL))<0)goto end;
    }
    stage="Finalize output";e=av_write_trailer(j.out);
    end: av_packet_free(&p);for(int k=0;k<count;k++)release(&tracks[k]);avformat_close_input(&j.in);
    if(j.out){if(j.out->pb&&!(j.out->oformat->flags&AVFMT_NOFILE)){int close=avio_closep(&j.out->pb);if(e>=0&&close<0)e=close;}avformat_free_context(j.out);}
    (*env)->ReleaseStringUTFChars(env,input,ip);(*env)->ReleaseStringUTFChars(env,output,op);(*env)->ReleaseStringUTFChars(env,fmt,format);(*env)->ReleaseStringUTFChars(env,video,vc);(*env)->ReleaseStringUTFChars(env,audio,ac);
    if(e>=0){notify(&j,100);return NULL;}
    char err[AV_ERROR_MAX_STRING_SIZE],msg[256];av_strerror(e,err,sizeof err);snprintf(msg,sizeof msg,"%s: %s (%d)",stage,err,e);return (*env)->NewStringUTF(env,msg);
}
