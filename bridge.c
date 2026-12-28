#include <jni.h>
#include <libavformat/avformat.h>
#include <libavutil/avutil.h>
#include <libavcodec/jni.h>

#ifdef __ANDROID__
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    return av_jni_set_java_vm(vm, NULL) < 0 ? JNI_ERR : JNI_VERSION_1_6;
}

#endif
JNIEXPORT jstring JNICALL Java_com_haiwaidao_ffmpegbridge_AvBridge_nativeVersion(
        JNIEnv *env, jclass type) {
    return (*env)->NewStringUTF(env, av_version_info());
}

static int remux(AVFormatContext *source, const char *path) {
    AVFormatContext *dest = NULL;
    AVPacket *packet = NULL;
    int status = avformat_alloc_output_context2(&dest, NULL, NULL, path);
    if (status < 0)
        return status;
    if (dest->oformat->flags & AVFMT_NOFILE) {
        status = AVERROR(EINVAL);
        goto done;
    }
    for (unsigned i = 0; i < source->nb_streams; ++i) {
        AVStream *stream = avformat_new_stream(dest, NULL);
        if (!stream) {
            status = AVERROR(ENOMEM);
            goto done;
        }
        status = avcodec_parameters_copy(stream->codecpar, source->streams[i]->codecpar);
        if (status < 0)
            goto done;
        stream->codecpar->codec_tag = 0;
        stream->time_base = source->streams[i]->time_base;
    }
    packet = av_packet_alloc();
    if (!packet) {
        status = AVERROR(ENOMEM);
        goto done;
    }
    status = avio_open(&dest->pb, path, AVIO_FLAG_WRITE);
    if (status < 0)
        goto done;
    status = avformat_write_header(dest, NULL);
    if (status < 0)
        goto done;
    while ((status = av_read_frame(source, packet)) >= 0) {
        unsigned index = packet->stream_index;
        if (index >= dest->nb_streams) {
            status = AVERROR_INVALIDDATA;
            goto done;
        }
        av_packet_rescale_ts(packet, source->streams[index]->time_base,
                             dest->streams[index]->time_base);
        packet->pos = -1;
        status = av_interleaved_write_frame(dest, packet);
        if (status < 0)
            goto done;
    }
    if (status == AVERROR_EOF)
        status = av_write_trailer(dest);
done:
    av_packet_free(&packet);
    int close_status = avio_closep(&dest->pb);
    avformat_free_context(dest);
    return status < 0 ? status : close_status;
}

JNIEXPORT jlong JNICALL Java_com_haiwaidao_ffmpegbridge_AvBridge_process(
        JNIEnv *env, jclass type, jbyteArray input, jbyteArray output) {
    AVFormatContext *source = NULL;
    jbyte *path = (*env)->GetByteArrayElements(env, input, NULL);
    if (!path)
        return -1;
    int status = avformat_open_input(&source, (const char *)path, NULL, NULL);
    (*env)->ReleaseByteArrayElements(env, input, path, JNI_ABORT);
    if (status >= 0)
        status = avformat_find_stream_info(source, NULL);
    jlong duration = -1;
    if (status >= 0) {
        if (source->duration != AV_NOPTS_VALUE)
            duration = source->duration;
        if (output) {
            path = (*env)->GetByteArrayElements(env, output, NULL);
            if (path) {
                status = remux(source, (const char *)path);
                (*env)->ReleaseByteArrayElements(env, output, path, JNI_ABORT);
            }
        }
    }
    avformat_close_input(&source);
    if (status < 0) {
        char message[AV_ERROR_MAX_STRING_SIZE];
        av_strerror(status, message, sizeof(message));
        jclass error = (*env)->FindClass(env, "java/io/IOException");
        if (error)
            (*env)->ThrowNew(env, error, message);
    }
    return duration;
}
