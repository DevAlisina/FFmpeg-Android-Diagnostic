#define CL_TARGET_OPENCL_VERSION 120
#include <jni.h>
#include <dlfcn.h>
#include <time.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdarg.h>
#include <CL/cl.h>
#include <vulkan/vulkan.h>
#include <libavutil/avutil.h>
#include <libavutil/hwcontext.h>
#include <libavutil/error.h>
#include <libavutil/pixfmt.h>
#include <libavutil/frame.h>
#include <libavutil/buffer.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavfilter/avfilter.h>
#include <libavfilter/buffersrc.h>
#include <libavfilter/buffersink.h>
#include <libavdevice/avdevice.h>
#include <libswscale/swscale.h>
#include <libswresample/swresample.h>
typedef struct { char *p; size_t n,cap; int failed; } J;
static void add(J *j,const char *fmt,...){
 if(j->failed)return; va_list a,b;va_start(a,fmt);va_copy(b,a);int n=vsnprintf(NULL,0,fmt,a);va_end(a);
 if(n<0){j->failed=1;va_end(b);return;}size_t need=j->n+(size_t)n+1;
 if(need>j->cap){size_t cap=need*2+1024;char *p=realloc(j->p,cap);if(!p){j->failed=1;va_end(b);return;}j->p=p;j->cap=cap;}
 vsnprintf(j->p+j->n,j->cap-j->n,fmt,b);va_end(b);j->n+=n;
}
static void str(J*j,const char*s){add(j,"\"");for(const unsigned char*p=(const unsigned char*)(s?s:"");*p;p++){if(*p=='"'||*p=='\\')add(j,"\\%c",*p);else if(*p<32||*p>=127)add(j,"\\u%04x",*p);else add(j,"%c",*p);}add(j,"\"");}
static double now(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec*1000.0+t.tv_nsec/1e6;}
static void error(J*j,int e){char b[AV_ERROR_MAX_STRING_SIZE];av_strerror(e,b,sizeof b);add(j,"{\"code\":%d,\"ok\":%s,\"message\":",e,e>=0?"true":"false");str(j,e>=0?"success":b);add(j,"}");}
static void hw(J*j,enum AVHWDeviceType type){AVBufferRef *d=NULL;double t=now();int e=av_hwdevice_ctx_create(&d,type,NULL,NULL,0);add(j,"{\"ms\":%.3f,\"result\":",now()-t);error(j,e);add(j,"}");av_buffer_unref(&d);}
static void opencl(J*j,int full){
 void*h=dlopen("libOpenCL.so",RTLD_NOW|RTLD_LOCAL);if(!h)h=dlopen("libOpenCL-pixel.so",RTLD_NOW|RTLD_LOCAL);
 if(!h){add(j,"{\"available\":false,\"error\":");str(j,dlerror());add(j,"}");return;}
 #define FN(n) __typeof__(&n) p_##n=(__typeof__(&n))dlsym(h,#n)
 FN(clGetPlatformIDs);FN(clGetPlatformInfo);FN(clGetDeviceIDs);FN(clGetDeviceInfo);
 FN(clCreateContext);FN(clCreateCommandQueue);FN(clCreateBuffer);FN(clCreateProgramWithSource);FN(clBuildProgram);FN(clGetProgramBuildInfo);FN(clCreateKernel);FN(clSetKernelArg);FN(clEnqueueNDRangeKernel);FN(clEnqueueReadBuffer);FN(clFinish);FN(clReleaseKernel);FN(clReleaseProgram);FN(clReleaseMemObject);FN(clReleaseCommandQueue);FN(clReleaseContext);
 cl_uint np=0;cl_int e=p_clGetPlatformIDs?p_clGetPlatformIDs(0,NULL,&np):CL_INVALID_OPERATION;
 add(j,"{\"available\":%s,\"status\":%d,\"platform_count\":%u,\"devices\":[",e==0&&np?"true":"false",e,np);
 cl_platform_id ps[16];cl_uint lim=np<16?np:16;int comma=0;
 if(e==0&&lim&&p_clGetDeviceIDs&&p_clGetDeviceInfo&&p_clGetPlatformInfo&&p_clGetPlatformIDs(lim,ps,NULL)==0){
 for(cl_uint i=0;i<lim;i++){cl_device_id ds[32];cl_uint nd=0;if(p_clGetDeviceIDs(ps[i],CL_DEVICE_TYPE_ALL,32,ds,&nd))continue;if(nd>32)nd=32;
 for(cl_uint k=0;k<nd;k++){if(comma++)add(j,",");add(j,"{");char b[4096];cl_device_type typ=0;p_clGetDeviceInfo(ds[k],CL_DEVICE_TYPE,sizeof typ,&typ,NULL);
 add(j,"\"type\":%llu",(unsigned long long)typ);
 const cl_device_info keys[]={CL_DEVICE_NAME,CL_DEVICE_VENDOR,CL_DEVICE_VERSION,CL_DRIVER_VERSION,CL_DEVICE_OPENCL_C_VERSION,CL_DEVICE_EXTENSIONS};const char*names[]={"name","vendor","version","driver","opencl_c","extensions"};
 for(int q=0;q<6;q++){memset(b,0,sizeof b);size_t sz=0;if(p_clGetDeviceInfo(ds[k],keys[q],sizeof b-1,b,&sz)==0){add(j,",\"%s\":",names[q]);str(j,b);}}
 cl_bool image=0;p_clGetDeviceInfo(ds[k],CL_DEVICE_IMAGE_SUPPORT,sizeof image,&image,NULL);add(j,",\"image_support\":%s",image?"true":"false");
 if(full&&(typ&CL_DEVICE_TYPE_GPU)){
 cl_context c=NULL;cl_command_queue q=NULL;cl_mem m=NULL;cl_program p=NULL;cl_kernel kn=NULL;int v[256]={0};int correct=0;double t=now();e=CL_INVALID_OPERATION;
 if(p_clCreateContext&&p_clCreateCommandQueue&&p_clCreateBuffer&&p_clCreateProgramWithSource&&p_clBuildProgram&&p_clCreateKernel&&p_clSetKernelArg&&p_clEnqueueNDRangeKernel&&p_clEnqueueReadBuffer&&p_clFinish&&p_clReleaseKernel&&p_clReleaseProgram&&p_clReleaseMemObject&&p_clReleaseCommandQueue&&p_clReleaseContext){
 const char*src="__kernel void test(__global int *v){int i=get_global_id(0);v[i]=i*i+7;}";
 c=p_clCreateContext(NULL,1,&ds[k],NULL,NULL,&e);if(!c||e)goto cleanup;
 q=p_clCreateCommandQueue(c,ds[k],0,&e);if(!q||e)goto cleanup;
 m=p_clCreateBuffer(c,CL_MEM_READ_WRITE,sizeof v,NULL,&e);if(!m||e)goto cleanup;
 p=p_clCreateProgramWithSource(c,1,&src,NULL,&e);if(!p||e)goto cleanup;
 e=p_clBuildProgram(p,1,&ds[k],NULL,NULL,NULL);if(e){if(p_clGetProgramBuildInfo){char log[4096]={0};p_clGetProgramBuildInfo(p,ds[k],CL_PROGRAM_BUILD_LOG,sizeof log-1,log,NULL);add(j,",\"build_log\":");str(j,log);}goto cleanup;}
 kn=p_clCreateKernel(p,"test",&e);if(!kn||e)goto cleanup;e=p_clSetKernelArg(kn,0,sizeof m,&m);if(e)goto cleanup;
 size_t work=256;e=p_clEnqueueNDRangeKernel(q,kn,1,NULL,&work,NULL,0,NULL,NULL);if(e)goto cleanup;
 e=p_clEnqueueReadBuffer(q,m,CL_TRUE,0,sizeof v,v,0,NULL,NULL);if(e)goto cleanup;e=p_clFinish(q);if(e)goto cleanup;
 correct=1;for(int x=0;x<256;x++)if(v[x]!=x*x+7)correct=0;
 cleanup: if(q)p_clFinish(q);if(kn)p_clReleaseKernel(kn);if(p)p_clReleaseProgram(p);if(m)p_clReleaseMemObject(m);if(q)p_clReleaseCommandQueue(q);if(c)p_clReleaseContext(c);
 }
 add(j,",\"kernel\":{\"status\":%d,\"correct\":%s,\"ms\":%.3f}",e,correct?"true":"false",now()-t);
 }
 add(j,"}");}}
 }
 add(j,"]}");dlclose(h);
}
static void vulkan(J*j){
 void*h=dlopen("libvulkan.so",RTLD_NOW|RTLD_LOCAL);
 if(!h){add(j,"{\"available\":false}");return;}
 PFN_vkGetInstanceProcAddr get=(PFN_vkGetInstanceProcAddr)dlsym(h,"vkGetInstanceProcAddr");
 PFN_vkEnumerateInstanceVersion ver=get?(PFN_vkEnumerateInstanceVersion)get(NULL,"vkEnumerateInstanceVersion"):NULL;
 uint32_t v=VK_API_VERSION_1_0;if(ver)ver(&v);add(j,"{\"available\":%s,\"loader_version\":\"%u.%u.%u\",\"devices\":[",get?"true":"false",VK_VERSION_MAJOR(v),VK_VERSION_MINOR(v),VK_VERSION_PATCH(v));
 PFN_vkCreateInstance create=get?(PFN_vkCreateInstance)get(NULL,"vkCreateInstance"):NULL;
 VkApplicationInfo app={.sType=VK_STRUCTURE_TYPE_APPLICATION_INFO,.apiVersion=VK_API_VERSION_1_0};
 VkInstanceCreateInfo ci={.sType=VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,.pApplicationInfo=&app};VkInstance inst=VK_NULL_HANDLE;
 VkResult e=create?create(&ci,NULL,&inst):VK_ERROR_INITIALIZATION_FAILED;
 if(e==VK_SUCCESS){
 PFN_vkEnumeratePhysicalDevices en=(PFN_vkEnumeratePhysicalDevices)get(inst,"vkEnumeratePhysicalDevices");
 PFN_vkGetPhysicalDeviceProperties props=(PFN_vkGetPhysicalDeviceProperties)get(inst,"vkGetPhysicalDeviceProperties");
 PFN_vkEnumerateDeviceExtensionProperties ext=(PFN_vkEnumerateDeviceExtensionProperties)get(inst,"vkEnumerateDeviceExtensionProperties");
 PFN_vkDestroyInstance destroy=(PFN_vkDestroyInstance)get(inst,"vkDestroyInstance");
 VkPhysicalDevice ds[16];uint32_t n=16;VkResult ee=en?en(inst,&n,ds):VK_ERROR_INITIALIZATION_FAILED;
 if((ee==VK_SUCCESS||ee==VK_INCOMPLETE)&&props){for(uint32_t i=0;i<n;i++){if(i)add(j,",");VkPhysicalDeviceProperties p;props(ds[i],&p);add(j,"{\"name\":");str(j,p.deviceName);add(j,",\"api\":\"%u.%u.%u\",\"driver_raw\":%u,\"extensions\":[",VK_VERSION_MAJOR(p.apiVersion),VK_VERSION_MINOR(p.apiVersion),VK_VERSION_PATCH(p.apiVersion),p.driverVersion);
 uint32_t count=0;if(ext&&ext(ds[i],NULL,&count,NULL)==VK_SUCCESS&&count<4096){VkExtensionProperties *es=calloc(count,sizeof *es);if(es){VkResult er=ext(ds[i],NULL,&count,es);if(er==VK_SUCCESS||er==VK_INCOMPLETE)for(uint32_t x=0;x<count;x++){if(x)add(j,",");str(j,es[x].extensionName);}free(es);}}add(j,"]}");}}
 if(destroy)destroy(inst,NULL);
 }
 add(j,"],\"instance_status\":%d}",e);dlclose(h);
}
static int frame_test(const char *filter,enum AVHWDeviceType type,double *ms,int *frames,unsigned long long *sum){
 AVFilterGraph*g=avfilter_graph_alloc();AVFilterContext *src=NULL,*sink=NULL,*f=NULL,*upload=NULL,*download=NULL,*fmt=NULL;AVBufferRef*d=NULL;AVFrame*in=NULL,*out=NULL;int e=AVERROR(ENOMEM);
 if(!g)goto done;g->nb_threads=2;
 const AVFilter*bf=avfilter_get_by_name("buffer"),*bs=avfilter_get_by_name("buffersink"),*ff=avfilter_get_by_name(filter);
 if(!bf||!bs||!ff){e=AVERROR_FILTER_NOT_FOUND;goto done;}
 e=avfilter_graph_create_filter(&src,bf,"in","video_size=320x240:pix_fmt=yuv420p:time_base=1/30:pixel_aspect=1/1",NULL,g);if(e<0)goto done;
 e=avfilter_graph_create_filter(&sink,bs,"out",NULL,NULL,g);if(e<0)goto done;
 e=avfilter_graph_create_filter(&f,ff,"test",NULL,NULL,g);if(e<0)goto done;
 if(type!=AV_HWDEVICE_TYPE_NONE){
 e=av_hwdevice_ctx_create(&d,type,NULL,NULL,0);if(e<0)goto done;
 e=avfilter_graph_create_filter(&upload,avfilter_get_by_name("hwupload"),"upload",NULL,NULL,g);if(e<0)goto done;
 upload->hw_device_ctx=av_buffer_ref(d);if(!upload->hw_device_ctx){e=AVERROR(ENOMEM);goto done;}
 e=avfilter_graph_create_filter(&download,avfilter_get_by_name("hwdownload"),"download",NULL,NULL,g);if(e<0)goto done;
 e=avfilter_graph_create_filter(&fmt,avfilter_get_by_name("format"),"format","pix_fmts=yuv420p",NULL,g);if(e<0)goto done;
 if((e=avfilter_link(src,0,upload,0))<0||(e=avfilter_link(upload,0,f,0))<0||(e=avfilter_link(f,0,download,0))<0||(e=avfilter_link(download,0,fmt,0))<0||(e=avfilter_link(fmt,0,sink,0))<0)goto done;
 }else if((e=avfilter_link(src,0,f,0))<0||(e=avfilter_link(f,0,sink,0))<0)goto done;
 e=avfilter_graph_config(g,NULL);if(e<0)goto done;
 in=av_frame_alloc();out=av_frame_alloc();if(!in||!out){e=AVERROR(ENOMEM);goto done;}
 in->format=AV_PIX_FMT_YUV420P;in->width=320;in->height=240;e=av_frame_get_buffer(in,32);if(e<0)goto done;
 double t=now();for(int i=0;i<12;i++){e=av_frame_make_writable(in);if(e<0)goto done;in->pts=i;for(int p=0;p<3;p++){int w=p?160:320,h=p?120:240;for(int y=0;y<h;y++)for(int x=0;x<w;x++)in->data[p][y*in->linesize[p]+x]=(x+y+i*3+p*31)&255;}
 e=av_buffersrc_add_frame_flags(src,in,AV_BUFFERSRC_FLAG_KEEP_REF);if(e<0)goto done;
 while((e=av_buffersink_get_frame(sink,out))>=0){(*frames)++;for(int y=0;y<out->height;y++)for(int x=0;x<out->width;x++)*sum+=out->data[0][y*out->linesize[0]+x];av_frame_unref(out);}if(e!=AVERROR(EAGAIN)&&e!=AVERROR_EOF)goto done;
 }e=av_buffersrc_add_frame_flags(src,NULL,0);if(e<0)goto done;while((e=av_buffersink_get_frame(sink,out))>=0){(*frames)++;av_frame_unref(out);}if(e==AVERROR_EOF)e=0;*ms=now()-t;
 done:av_frame_free(&in);av_frame_free(&out);avfilter_graph_free(&g);av_buffer_unref(&d);return e;
}
static void encode_test(J*j,const char*name){
 const AVCodec*c=avcodec_find_encoder_by_name(name);if(!c){add(j,"{\"available\":false}");return;}
 AVCodecContext*ctx=avcodec_alloc_context3(c);AVFrame*f=av_frame_alloc();AVPacket*p=av_packet_alloc();int e=AVERROR(ENOMEM),packets=0;long long bytes=0;double t=now();
 if(!ctx||!f||!p)goto done;ctx->width=320;ctx->height=240;ctx->pix_fmt=AV_PIX_FMT_YUV420P;ctx->time_base=(AVRational){1,30};ctx->framerate=(AVRational){30,1};ctx->bit_rate=400000;ctx->thread_count=2;
 e=avcodec_open2(ctx,c,NULL);if(e<0)goto done;f->width=ctx->width;f->height=ctx->height;f->format=ctx->pix_fmt;e=av_frame_get_buffer(f,32);if(e<0)goto done;
 for(int i=0;i<=12;i++){if(i<12){e=av_frame_make_writable(f);if(e<0)goto done;f->pts=i;for(int k=0;k<3;k++){int w=k?160:320,h=k?120:240;for(int y=0;y<h;y++)for(int x=0;x<w;x++)f->data[k][y*f->linesize[k]+x]=(x+y+i*2+k*21)&255;}}
 e=avcodec_send_frame(ctx,i<12?f:NULL);if(e<0)goto done;while((e=avcodec_receive_packet(ctx,p))>=0){packets++;bytes+=p->size;av_packet_unref(p);}if(e!=AVERROR(EAGAIN)&&e!=AVERROR_EOF)goto done;}e=0;
 done:add(j,"{\"ms\":%.3f,\"packets\":%d,\"bytes\":%lld,\"result\":",now()-t,packets,bytes);error(j,e);add(j,"}");avcodec_free_context(&ctx);av_frame_free(&f);av_packet_free(&p);
}
JNIEXPORT jstring JNICALL Java_org_kudopixel_ffmpegdiagnostic_MainActivity_nativeRun(JNIEnv*env,jclass clazz,jboolean full){
 J j={0};add(&j,"{\"version\":");str(&j,av_version_info());add(&j,",\"configuration\":");str(&j,avcodec_configuration());add(&j,",\"license\":");str(&j,avcodec_license());
 add(&j,",\"versions\":{\"avutil\":%u,\"avcodec\":%u,\"avformat\":%u,\"avfilter\":%u,\"avdevice\":%u,\"swscale\":%u,\"swresample\":%u}",avutil_version(),avcodec_version(),avformat_version(),avfilter_version(),avdevice_version(),swscale_version(),swresample_version());
 void *it=NULL;const AVCodec*c;int n=0,enc=0,dec=0;add(&j,",\"codecs\":[");while((c=av_codec_iterate(&it))){if(n++)add(&j,",");add(&j,"{\"name\":");str(&j,c->name);add(&j,",\"encoder\":%s,\"decoder\":%s}",av_codec_is_encoder(c)?"true":"false",av_codec_is_decoder(c)?"true":"false");enc+=!!av_codec_is_encoder(c);dec+=!!av_codec_is_decoder(c);}add(&j,"],\"encoders\":%d,\"decoders\":%d,\"filters\":[",enc,dec);
 it=NULL;n=0;const AVFilter*f;while((f=av_filter_iterate(&it))){if(n++)add(&j,",");str(&j,f->name);}add(&j,"],\"filter_count\":%d,\"demuxers\":[",n);
 it=NULL;n=0;const AVInputFormat*in;while((in=av_demuxer_iterate(&it))){if(n++)add(&j,",");str(&j,in->name);}add(&j,"],\"muxers\":[");it=NULL;n=0;const AVOutputFormat*out;while((out=av_muxer_iterate(&it))){if(n++)add(&j,",");str(&j,out->name);}add(&j,"],\"protocols\":[");it=NULL;n=0;const char*proto;while((proto=avio_enum_protocols(&it,0))){if(n++)add(&j,",");str(&j,proto);}add(&j,"],\"opencl\":");opencl(&j,full);add(&j,",\"vulkan\":");vulkan(&j);
 if(full){add(&j,",\"ffmpeg_hwdevices\":{\"opencl\":");hw(&j,AV_HWDEVICE_TYPE_OPENCL);add(&j,",\"vulkan\":");hw(&j,AV_HWDEVICE_TYPE_VULKAN);add(&j,"},\"filter_tests\":[");
 const char*names[]={"avgblur","avgblur_opencl","avgblur_vulkan","libplacebo"};enum AVHWDeviceType types[]={AV_HWDEVICE_TYPE_NONE,AV_HWDEVICE_TYPE_OPENCL,AV_HWDEVICE_TYPE_VULKAN,AV_HWDEVICE_TYPE_VULKAN};
 for(int i=0;i<4;i++){double ms=0;int frames=0;unsigned long long sum=0;int e=frame_test(names[i],types[i],&ms,&frames,&sum);if(i)add(&j,",");add(&j,"{\"name\":");str(&j,names[i]);add(&j,",\"ms\":%.3f,\"frames\":%d,\"luma_sum\":%llu,\"result\":",ms,frames,sum);error(&j,e);add(&j,"}");}
 add(&j,"],\"encoding\":{\"libx264\":");encode_test(&j,"libx264");add(&j,",\"h264_mediacodec\":");encode_test(&j,"h264_mediacodec");add(&j,"}");}
 add(&j,"}");jstring result=(*env)->NewStringUTF(env,j.failed?"{\"error\":\"out of memory\"}":j.p);free(j.p);return result;
}
