#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <unistd.h>

#ifndef USBFS_JNI_CLASS
#error "USBFS_JNI_CLASS must be defined"
#endif

#define LOG_TAG "UsbfsBridge"
#define MAX_URB_BUFFER (1024 * 1024)
#define MAX_ISO_PACKETS 1024
#define MAX_INFLIGHT_URBS 256

#define RESULT_COMPLETED 1
#define RESULT_TIMEOUT 0
#define RESULT_CANCELED (-2)
#define RESULT_ENODEV (-19)

typedef struct NativeUrbNode {
    int32_t seq_num;
    int is_in;
    int is_iso;
    int32_t num_packets;
    uint32_t buf_len;
    int32_t *orig_offsets;
    uint8_t *data_buf;
    struct usbdevfs_urb *urb;
    int canceled;
    struct NativeUrbNode *next;
} NativeUrbNode;

typedef struct UsbfsSession {
    int fd; /* Borrowed from UsbDeviceConnection; never closed here */
    int wake_pipe[2];
    pthread_mutex_t lock;
    int closing;
    size_t inflight_count;
    NativeUrbNode *head;
} UsbfsSession;

static int32_t canonical_neg_errno(int err) {
    if (err == 0) {
        return 0;
    }
    int pos = err < 0 ? -err : err;
    switch (pos) {
        case ENOENT:
            return -2;
        case EIO:
            return -5;
        case EXDEV:
            return -18;
        case ENODEV:
        case EBADF:
        case EACCES:
        case EPERM:
            return -19;
        case EINVAL:
            return -22;
        case EPIPE:
            return -32;
        case EPROTO:
            return -71;
        case EOVERFLOW:
            return -75;
        case EILSEQ:
            return -84;
        case ECONNRESET:
        case ECANCELED:
            return -104;
        case ESHUTDOWN:
            return -108;
        case ETIMEDOUT:
            return -110;
        default:
            return -32; /* EPIPE fallback */
    }
}

static uint32_t read_be32(const uint8_t *p) {
    return ((uint32_t)p[0] << 24) |
           ((uint32_t)p[1] << 16) |
           ((uint32_t)p[2] << 8) |
           ((uint32_t)p[3]);
}

static void write_be32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)((v >> 24) & 0xFF);
    p[1] = (uint8_t)((v >> 16) & 0xFF);
    p[2] = (uint8_t)((v >> 8) & 0xFF);
    p[3] = (uint8_t)(v & 0xFF);
}

static void free_urb_node(NativeUrbNode *node) {
    if (!node) {
        return;
    }
    free(node->orig_offsets);
    free(node->data_buf);
    free(node->urb);
    free(node);
}

static int has_seq_locked(const UsbfsSession *session, int32_t seq_num) {
    const NativeUrbNode *cur = session->head;
    while (cur) {
        if (cur->seq_num == seq_num) {
            return 1;
        }
        cur = cur->next;
    }
    return 0;
}

static void unlink_node_locked(UsbfsSession *session, NativeUrbNode *target) {
    NativeUrbNode **pp = &session->head;
    while (*pp) {
        if (*pp == target) {
            *pp = target->next;
            target->next = NULL;
            if (session->inflight_count > 0) {
                session->inflight_count--;
            }
            return;
        }
        pp = &((*pp)->next);
    }
}

static jlong JNICALL nativeCreateSession(JNIEnv *env, jclass clazz, jint fd) {
    (void)env;
    (void)clazz;
    if (fd < 0) {
        return 0;
    }

    UsbfsSession *session = (UsbfsSession *)calloc(1, sizeof(UsbfsSession));
    if (!session) {
        return 0;
    }
    session->fd = (int)fd;
    session->wake_pipe[0] = -1;
    session->wake_pipe[1] = -1;

    if (pipe(session->wake_pipe) != 0) {
        free(session);
        return 0;
    }

    for (int i = 0; i < 2; i++) {
        int flags = fcntl(session->wake_pipe[i], F_GETFL, 0);
        if (flags >= 0) {
            (void)fcntl(session->wake_pipe[i], F_SETFL, flags | O_NONBLOCK);
        }
    }

    if (pthread_mutex_init(&session->lock, NULL) != 0) {
        close(session->wake_pipe[0]);
        close(session->wake_pipe[1]);
        free(session);
        return 0;
    }

    return (jlong)(intptr_t)session;
}

static jint JNICALL nativeClearHalt(JNIEnv *env, jclass clazz, jint fd, jint endpointAddress) {
    (void)env;
    (void)clazz;
    if (fd < 0) {
        return -19;
    }
    unsigned int ep = (unsigned int)(endpointAddress & 0xFF);
    /* Never issue USBDEVFS_CLEAR_HALT on default control endpoint EP0. */
    if ((ep & 0x0FU) == 0U) {
        return 0;
    }
    if (ioctl((int)fd, USBDEVFS_CLEAR_HALT, &ep) < 0) {
        return canonical_neg_errno(errno);
    }
    return 0;
}

static jint JNICALL nativeSubmitBulkOrInt(
    JNIEnv *env,
    jclass clazz,
    jlong handle,
    jint seqNum,
    jint epAddr,
    jboolean isInterrupt,
    jboolean isIn,
    jint wireFlags,
    jint bufferLength,
    jbyteArray outData
) {
    (void)clazz;
    UsbfsSession *session = (UsbfsSession *)(intptr_t)handle;
    if (!session || bufferLength < 0 || bufferLength > MAX_URB_BUFFER) {
        return -22;
    }

    uint32_t alloc_len = bufferLength > 0 ? (uint32_t)bufferLength : 1U;
    uint8_t *data_buf = (uint8_t *)calloc(1, alloc_len);
    if (!data_buf) {
        return -32;
    }

    if (!isIn && bufferLength > 0) {
        if (!outData) {
            free(data_buf);
            return -22;
        }
        jsize arr_len = (*env)->GetArrayLength(env, outData);
        if (arr_len < bufferLength) {
            free(data_buf);
            return -22;
        }
        (*env)->GetByteArrayRegion(env, outData, 0, bufferLength, (jbyte *)data_buf);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            free(data_buf);
            return -22;
        }
    }

    struct usbdevfs_urb *urb = (struct usbdevfs_urb *)calloc(1, sizeof(struct usbdevfs_urb));
    NativeUrbNode *node = (NativeUrbNode *)calloc(1, sizeof(NativeUrbNode));
    if (!urb || !node) {
        free(data_buf);
        free(urb);
        free(node);
        return -32;
    }

    node->seq_num = (int32_t)seqNum;
    node->is_in = isIn ? 1 : 0;
    node->is_iso = 0;
    node->num_packets = 0;
    node->buf_len = (uint32_t)bufferLength;
    node->data_buf = data_buf;
    node->urb = urb;

    urb->type = isInterrupt ? USBDEVFS_URB_TYPE_INTERRUPT : USBDEVFS_URB_TYPE_BULK;
    urb->endpoint = (unsigned char)(epAddr & 0xFF);
    urb->buffer = data_buf;
    urb->buffer_length = (int)bufferLength;
    urb->flags = (!isIn && ((uint32_t)wireFlags & 0x40U)) ? USBDEVFS_URB_ZERO_PACKET : 0U;
    urb->usercontext = node;

    pthread_mutex_lock(&session->lock);
    if (session->closing || session->inflight_count >= MAX_INFLIGHT_URBS || has_seq_locked(session, node->seq_num)) {
        pthread_mutex_unlock(&session->lock);
        free_urb_node(node);
        return -22;
    }
    node->next = session->head;
    session->head = node;
    session->inflight_count++;

    int rc = ioctl(session->fd, USBDEVFS_SUBMITURB, urb);
    int saved_errno = errno;
    if (rc < 0) {
        unlink_node_locked(session, node);
        pthread_mutex_unlock(&session->lock);
        free_urb_node(node);
        return canonical_neg_errno(saved_errno);
    }
    pthread_mutex_unlock(&session->lock);
    return 0;
}

static jint JNICALL nativeSubmitIso(
    JNIEnv *env,
    jclass clazz,
    jlong handle,
    jint seqNum,
    jint epAddr,
    jboolean isIn,
    jint bufferLength,
    jint numPackets,
    jbyteArray outData,
    jbyteArray isoDescriptorsBE
) {
    (void)clazz;
    UsbfsSession *session = (UsbfsSession *)(intptr_t)handle;
    if (!session || numPackets <= 0 || numPackets > MAX_ISO_PACKETS ||
        bufferLength < 0 || bufferLength > MAX_URB_BUFFER || !isoDescriptorsBE) {
        return -22;
    }

    jsize desc_len = (*env)->GetArrayLength(env, isoDescriptorsBE);
    if (desc_len < numPackets * 16) {
        return -22;
    }

    uint8_t *desc_bytes = (uint8_t *)malloc((size_t)numPackets * 16U);
    int32_t *orig_offsets = (int32_t *)calloc((size_t)numPackets, sizeof(int32_t));
    uint32_t *pkt_lengths = (uint32_t *)calloc((size_t)numPackets, sizeof(uint32_t));
    if (!desc_bytes || !orig_offsets || !pkt_lengths) {
        free(desc_bytes);
        free(orig_offsets);
        free(pkt_lengths);
        return -32;
    }

    (*env)->GetByteArrayRegion(env, isoDescriptorsBE, 0, numPackets * 16, (jbyte *)desc_bytes);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        free(desc_bytes);
        free(orig_offsets);
        free(pkt_lengths);
        return -22;
    }

    uint64_t total_pkt_len = 0;
    for (int32_t i = 0; i < numPackets; i++) {
        const uint8_t *entry = desc_bytes + ((size_t)i * 16U);
        int32_t off = (int32_t)read_be32(entry);
        int32_t len = (int32_t)read_be32(entry + 4);
        if (off < 0 || len < 0 ||
            ((uint64_t)(uint32_t)off + (uint64_t)(uint32_t)len) > (uint64_t)(uint32_t)bufferLength) {
            free(desc_bytes);
            free(orig_offsets);
            free(pkt_lengths);
            return -22;
        }
        orig_offsets[i] = off;
        pkt_lengths[i] = (uint32_t)len;
        total_pkt_len += (uint64_t)(uint32_t)len;
        if (total_pkt_len > (uint64_t)MAX_URB_BUFFER) {
            free(desc_bytes);
            free(orig_offsets);
            free(pkt_lengths);
            return -22;
        }
    }
    free(desc_bytes);

    uint32_t alloc_len = total_pkt_len > 0 ? (uint32_t)total_pkt_len : 1U;
    uint8_t *data_buf = (uint8_t *)calloc(1, alloc_len);
    if (!data_buf) {
        free(orig_offsets);
        free(pkt_lengths);
        return -32;
    }

    if (!isIn && total_pkt_len > 0) {
        if (!outData || (*env)->GetArrayLength(env, outData) < bufferLength) {
            free(data_buf);
            free(orig_offsets);
            free(pkt_lengths);
            return -22;
        }
        jbyte *raw_out = (*env)->GetByteArrayElements(env, outData, NULL);
        if (!raw_out) {
            free(data_buf);
            free(orig_offsets);
            free(pkt_lengths);
            return -32;
        }
        uint32_t cursor = 0;
        for (int32_t i = 0; i < numPackets; i++) {
            uint32_t len = pkt_lengths[i];
            if (len > 0) {
                memcpy(data_buf + cursor, (const uint8_t *)raw_out + orig_offsets[i], len);
                cursor += len;
            }
        }
        (*env)->ReleaseByteArrayElements(env, outData, raw_out, JNI_ABORT);
    }

    size_t urb_size = sizeof(struct usbdevfs_urb) +
                      (size_t)numPackets * sizeof(struct usbdevfs_iso_packet_desc);
    struct usbdevfs_urb *urb = (struct usbdevfs_urb *)calloc(1, urb_size);
    NativeUrbNode *node = (NativeUrbNode *)calloc(1, sizeof(NativeUrbNode));
    if (!urb || !node) {
        free(data_buf);
        free(orig_offsets);
        free(pkt_lengths);
        free(urb);
        free(node);
        return -32;
    }

    node->seq_num = (int32_t)seqNum;
    node->is_in = isIn ? 1 : 0;
    node->is_iso = 1;
    node->num_packets = numPackets;
    node->buf_len = (uint32_t)total_pkt_len;
    node->orig_offsets = orig_offsets;
    node->data_buf = data_buf;
    node->urb = urb;

    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = (unsigned char)(epAddr & 0xFF);
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = data_buf;
    urb->buffer_length = (int)total_pkt_len;
    urb->number_of_packets = (int)numPackets;
    urb->usercontext = node;
    for (int32_t i = 0; i < numPackets; i++) {
        urb->iso_frame_desc[i].length = pkt_lengths[i];
    }
    free(pkt_lengths);

    pthread_mutex_lock(&session->lock);
    if (session->closing || session->inflight_count >= MAX_INFLIGHT_URBS || has_seq_locked(session, node->seq_num)) {
        pthread_mutex_unlock(&session->lock);
        free_urb_node(node);
        return -22;
    }
    node->next = session->head;
    session->head = node;
    session->inflight_count++;

    int rc = ioctl(session->fd, USBDEVFS_SUBMITURB, urb);
    int saved_errno = errno;
    if (rc < 0) {
        unlink_node_locked(session, node);
        pthread_mutex_unlock(&session->lock);
        free_urb_node(node);
        return canonical_neg_errno(saved_errno);
    }
    pthread_mutex_unlock(&session->lock);
    return 0;
}

static jint JNICALL nativeCancelUrb(JNIEnv *env, jclass clazz, jlong handle, jint seqNum) {
    (void)env;
    (void)clazz;
    UsbfsSession *session = (UsbfsSession *)(intptr_t)handle;
    if (!session) {
        return 0;
    }

    int found = 0;
    pthread_mutex_lock(&session->lock);
    NativeUrbNode *cur = session->head;
    while (cur) {
        if (cur->seq_num == (int32_t)seqNum) {
            cur->canceled = 1;
            if (cur->urb) {
                (void)ioctl(session->fd, USBDEVFS_DISCARDURB, cur->urb);
            }
            found = 1;
            break;
        }
        cur = cur->next;
    }
    pthread_mutex_unlock(&session->lock);
    return found ? 1 : 0;
}

static void JNICALL nativeCancelAll(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    UsbfsSession *session = (UsbfsSession *)(intptr_t)handle;
    if (!session) {
        return;
    }

    pthread_mutex_lock(&session->lock);
    session->closing = 1;
    NativeUrbNode *cur = session->head;
    while (cur) {
        cur->canceled = 1;
        if (cur->urb) {
            (void)ioctl(session->fd, USBDEVFS_DISCARDURB, cur->urb);
        }
        cur = cur->next;
    }
    pthread_mutex_unlock(&session->lock);

    if (session->wake_pipe[1] >= 0) {
        uint8_t b = 1;
        (void)write(session->wake_pipe[1], &b, 1);
    }
}

static jobjectArray JNICALL nativeReapUrb(
    JNIEnv *env,
    jclass clazz,
    jlong handle,
    jint timeoutMs,
    jintArray metaOut
) {
    (void)clazz;
    UsbfsSession *session = (UsbfsSession *)(intptr_t)handle;
    if (!session || !metaOut || (*env)->GetArrayLength(env, metaOut) < 7) {
        return NULL;
    }

    jint meta[7] = {RESULT_TIMEOUT, 0, 0, 0, 0, 0, 0};
    struct usbdevfs_urb *reaped_urb = NULL;

    while (1) {
        if (ioctl(session->fd, USBDEVFS_REAPURBNDELAY, &reaped_urb) == 0 && reaped_urb != NULL) {
            break;
        }
        int err = errno;
        if (err == ENODEV || err == EBADF || err == ESHUTDOWN) {
            meta[0] = RESULT_ENODEV;
            (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
            return NULL;
        }
        if (err != EAGAIN && err != EINTR) {
            meta[0] = RESULT_TIMEOUT;
            (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
            return NULL;
        }

        struct pollfd pfds[2];
        pfds[0].fd = session->fd;
        pfds[0].events = POLLOUT;
        pfds[0].revents = 0;
        pfds[1].fd = session->wake_pipe[0];
        pfds[1].events = POLLIN;
        pfds[1].revents = 0;

        int prc = poll(pfds, 2, (int)timeoutMs);
        if (prc <= 0) {
            meta[0] = RESULT_TIMEOUT;
            (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
            return NULL;
        }
        if (pfds[1].revents & POLLIN) {
            uint8_t drain[16];
            (void)read(session->wake_pipe[0], drain, sizeof(drain));
            meta[0] = RESULT_TIMEOUT;
            (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
            return NULL;
        }
        if (pfds[0].revents & (POLLERR | POLLHUP | POLLNVAL)) {
            meta[0] = RESULT_ENODEV;
            (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
            return NULL;
        }
    }

    NativeUrbNode *node = (NativeUrbNode *)reaped_urb->usercontext;
    pthread_mutex_lock(&session->lock);
    if (node) {
        unlink_node_locked(session, node);
    }
    int was_canceled = (!node || node->canceled);
    pthread_mutex_unlock(&session->lock);

    if (was_canceled) {
        free_urb_node(node);
        meta[0] = RESULT_CANCELED;
        (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
        return NULL;
    }

    jclass byte_arr_cls = (*env)->FindClass(env, "[B");
    if (!byte_arr_cls) {
        free_urb_node(node);
        meta[0] = RESULT_TIMEOUT;
        (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
        return NULL;
    }
    jobjectArray result_pair = (*env)->NewObjectArray(env, 2, byte_arr_cls, NULL);
    (*env)->DeleteLocalRef(env, byte_arr_cls);
    if (!result_pair) {
        free_urb_node(node);
        meta[0] = RESULT_TIMEOUT;
        (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
        return NULL;
    }

    if (!node->is_iso) {
        int32_t st = canonical_neg_errno(reaped_urb->status);
        if (st == -75 && node->is_in && reaped_urb->type == USBDEVFS_URB_TYPE_INTERRUPT && reaped_urb->actual_length > 0) {
            /* Match native xHCI tolerance for Interrupt IN EOVERFLOW with valid payload */
            st = 0;
        }
        int32_t act = 0;
        if (st == 0 && reaped_urb->actual_length > 0 &&
            (uint32_t)reaped_urb->actual_length <= node->buf_len) {
            act = (int32_t)reaped_urb->actual_length;
        }
        if (node->is_in && st == 0 && act > 0) {
            jbyteArray in_arr = (*env)->NewByteArray(env, act);
            if (in_arr) {
                (*env)->SetByteArrayRegion(env, in_arr, 0, act, (const jbyte *)node->data_buf);
                (*env)->SetObjectArrayElement(env, result_pair, 0, in_arr);
                (*env)->DeleteLocalRef(env, in_arr);
            }
        }
        meta[0] = RESULT_COMPLETED;
        meta[1] = node->seq_num;
        meta[2] = st;
        meta[3] = act;
        meta[4] = 0;
        meta[5] = 0;
        meta[6] = 0;
    } else {
        int32_t n = node->num_packets;
        uint32_t total_actual = 0;
        int32_t err_count = 0;
        uint8_t *iso_wire = (uint8_t *)malloc((size_t)n * 16U);
        if (!iso_wire) {
            free_urb_node(node);
            meta[0] = RESULT_TIMEOUT;
            (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
            return NULL;
        }

        for (int32_t i = 0; i < n; i++) {
            uint32_t pkt_len = reaped_urb->iso_frame_desc[i].length;
            uint32_t pkt_act = reaped_urb->iso_frame_desc[i].actual_length;
            if (pkt_act > pkt_len) {
                pkt_act = pkt_len;
            }
            int32_t pkt_st = canonical_neg_errno((int)reaped_urb->iso_frame_desc[i].status);
            if (pkt_st != 0) {
                err_count++;
            }
            total_actual += pkt_act;

            uint8_t *dst = iso_wire + ((size_t)i * 16U);
            write_be32(dst, (uint32_t)node->orig_offsets[i]);
            write_be32(dst + 4, pkt_len);
            write_be32(dst + 8, pkt_act);
            write_be32(dst + 12, (uint32_t)pkt_st);
        }

        jbyteArray iso_arr = (*env)->NewByteArray(env, n * 16);
        if (iso_arr) {
            (*env)->SetByteArrayRegion(env, iso_arr, 0, n * 16, (const jbyte *)iso_wire);
            (*env)->SetObjectArrayElement(env, result_pair, 1, iso_arr);
            (*env)->DeleteLocalRef(env, iso_arr);
        }
        free(iso_wire);

        if (node->is_in && total_actual > 0 && total_actual <= node->buf_len) {
            uint8_t *compact = (uint8_t *)malloc(total_actual);
            if (compact) {
                uint32_t src_cursor = 0;
                uint32_t dst_cursor = 0;
                for (int32_t i = 0; i < n; i++) {
                    uint32_t pkt_len = reaped_urb->iso_frame_desc[i].length;
                    uint32_t pkt_act = reaped_urb->iso_frame_desc[i].actual_length;
                    if (pkt_act > pkt_len) {
                        pkt_act = pkt_len;
                    }
                    if (pkt_act > 0 && src_cursor + pkt_act <= node->buf_len &&
                        dst_cursor + pkt_act <= total_actual) {
                        memcpy(compact + dst_cursor, node->data_buf + src_cursor, pkt_act);
                        dst_cursor += pkt_act;
                    }
                    src_cursor += pkt_len;
                }
                jbyteArray in_arr = (*env)->NewByteArray(env, (jsize)dst_cursor);
                if (in_arr) {
                    (*env)->SetByteArrayRegion(env, in_arr, 0, (jsize)dst_cursor, (const jbyte *)compact);
                    (*env)->SetObjectArrayElement(env, result_pair, 0, in_arr);
                    (*env)->DeleteLocalRef(env, in_arr);
                }
                free(compact);
            }
        }

        meta[0] = RESULT_COMPLETED;
        meta[1] = node->seq_num;
        meta[2] = canonical_neg_errno(reaped_urb->status);
        meta[3] = (int32_t)total_actual;
        meta[4] = (int32_t)reaped_urb->start_frame;
        meta[5] = n;
        meta[6] = err_count;
    }

    free_urb_node(node);
    (*env)->SetIntArrayRegion(env, metaOut, 0, 7, meta);
    return result_pair;
}

static void JNICALL nativeDestroySession(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    UsbfsSession *session = (UsbfsSession *)(intptr_t)handle;
    if (!session) {
        return;
    }

    for (int attempt = 0; attempt < 20; attempt++) {
        pthread_mutex_lock(&session->lock);
        int empty = (session->head == NULL);
        pthread_mutex_unlock(&session->lock);
        if (empty) {
            break;
        }

        struct usbdevfs_urb *reaped_urb = NULL;
        if (ioctl(session->fd, USBDEVFS_REAPURBNDELAY, &reaped_urb) == 0 && reaped_urb != NULL) {
            NativeUrbNode *node = (NativeUrbNode *)reaped_urb->usercontext;
            pthread_mutex_lock(&session->lock);
            if (node) {
                unlink_node_locked(session, node);
            }
            pthread_mutex_unlock(&session->lock);
            free_urb_node(node);
            continue;
        }
        int err = errno;
        if (err == ENODEV || err == EBADF || err == ESHUTDOWN) {
            break;
        }
        struct pollfd pfd = { .fd = session->fd, .events = POLLOUT, .revents = 0 };
        (void)poll(&pfd, 1, 10);
    }

    pthread_mutex_lock(&session->lock);
    NativeUrbNode *cur = session->head;
    session->head = NULL;
    session->inflight_count = 0;
    pthread_mutex_unlock(&session->lock);

    while (cur) {
        NativeUrbNode *next = cur->next;
        free_urb_node(cur);
        cur = next;
    }

    if (session->wake_pipe[0] >= 0) {
        close(session->wake_pipe[0]);
    }
    if (session->wake_pipe[1] >= 0) {
        close(session->wake_pipe[1]);
    }
    pthread_mutex_destroy(&session->lock);
    free(session);
}

static jboolean JNICALL nativeConfigureTcpKeepAlive(
        JNIEnv *env,
        jclass clazz,
        jint fd,
        jint idle_sec,
        jint interval_sec,
        jint probe_count) {
    (void)env;
    (void)clazz;
    if (fd < 0 || idle_sec <= 0 || interval_sec <= 0 || probe_count <= 0) {
        return JNI_FALSE;
    }
    int enable = 1;
    int idle = (int)idle_sec;
    int interval = (int)interval_sec;
    int count = (int)probe_count;
    if (setsockopt(fd, SOL_SOCKET, SO_KEEPALIVE, &enable, sizeof(enable)) != 0) {
        return JNI_FALSE;
    }
    if (setsockopt(fd, IPPROTO_TCP, TCP_KEEPIDLE, &idle, sizeof(idle)) != 0) {
        return JNI_FALSE;
    }
    if (setsockopt(fd, IPPROTO_TCP, TCP_KEEPINTVL, &interval, sizeof(interval)) != 0) {
        return JNI_FALSE;
    }
    if (setsockopt(fd, IPPROTO_TCP, TCP_KEEPCNT, &count, sizeof(count)) != 0) {
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

static const JNINativeMethod kMethods[] = {
    {"nativeCreateSession", "(I)J", (void *)nativeCreateSession},
    {"nativeConfigureTcpKeepAlive", "(IIII)Z", (void *)nativeConfigureTcpKeepAlive},
    {"nativeClearHalt", "(II)I", (void *)nativeClearHalt},
    {"nativeSubmitBulkOrInt", "(JIIZZII[B)I", (void *)nativeSubmitBulkOrInt},
    {"nativeSubmitIso", "(JIIZII[B[B)I", (void *)nativeSubmitIso},
    {"nativeCancelUrb", "(JI)I", (void *)nativeCancelUrb},
    {"nativeCancelAll", "(J)V", (void *)nativeCancelAll},
    {"nativeReapUrb", "(JI[I)[[B", (void *)nativeReapUrb},
    {"nativeDestroySession", "(J)V", (void *)nativeDestroySession},
};

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK || !env) {
        return JNI_ERR;
    }
    jclass cls = (*env)->FindClass(env, USBFS_JNI_CLASS);
    if (!cls) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "Class not found: %s", USBFS_JNI_CLASS);
        return JNI_ERR;
    }
    if ((*env)->RegisterNatives(env, cls, kMethods, (jint)(sizeof(kMethods) / sizeof(kMethods[0]))) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "RegisterNatives failed");
        (*env)->DeleteLocalRef(env, cls);
        return JNI_ERR;
    }
    (*env)->DeleteLocalRef(env, cls);
    return JNI_VERSION_1_6;
}
