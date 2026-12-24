#import "WebDAVHTTP.h"
#import <curl/curl.h>

// Only explicitly entered http:// destinations use libcurl. URLSession retains
// its normal App Transport Security policy for all other network traffic.
typedef struct {
    __unsafe_unretained NSMutableData *body;
    NSUInteger limit;
    BOOL overflow;
} WebDAVBuffer;

static size_t appendData(char *bytes, size_t size, size_t count, void *context) {
    WebDAVBuffer *buffer = context;
    size_t length = size * count;
    if (length > buffer->limit - buffer->body.length) {
        buffer->overflow = YES;
        return 0;
    }
    [buffer->body appendBytes:bytes length:length];
    return length;
}

@implementation WebDAVHTTP
+ (NSHTTPURLResponse *)sendRequest:(NSURLRequest *)request
                             body:(NSMutableData *)body
                            limit:(NSUInteger)limit
                            error:(NSError **)error {
    BOOL uploading = [request.HTTPMethod isEqualToString:@"PUT"];
    NSURL *url = request.URL;
    if (![url.scheme.lowercaseString isEqualToString:@"http"] || !url.host.length ||
        url.user || url.password || (!uploading && ![request.HTTPMethod isEqualToString:@"GET"])) {
        if (error) *error = [NSError errorWithDomain:NSURLErrorDomain code:NSURLErrorBadURL userInfo:nil];
        return nil;
    }

    static dispatch_once_t once;
    static CURLcode initialization;
    dispatch_once(&once, ^{ initialization = curl_global_init(CURL_GLOBAL_DEFAULT); });
    CURL *curl = initialization == CURLE_OK ? curl_easy_init() : NULL;
    if (!curl) {
        if (error) *error = [NSError errorWithDomain:NSURLErrorDomain code:NSURLErrorUnknown userInfo:nil];
        return nil;
    }
    struct curl_slist *headers = NULL;
    WebDAVBuffer buffer = {body, limit, NO};
    @try {
        NSDictionary<NSString *, NSString *> *fields = request.allHTTPHeaderFields;
        for (NSString *name in fields) {
            NSString *line = [NSString stringWithFormat:@"%@: %@", name, fields[name]];
            struct curl_slist *updated = curl_slist_append(headers, line.UTF8String);
            if (!updated) {
                if (error) *error = [NSError errorWithDomain:NSURLErrorDomain code:NSURLErrorUnknown userInfo:nil];
                return nil;
            }
            headers = updated;
        }
        curl_easy_setopt(curl, CURLOPT_URL, url.absoluteString.UTF8String);
        curl_easy_setopt(curl, CURLOPT_PROTOCOLS_STR, "http");
        curl_easy_setopt(curl, CURLOPT_FOLLOWLOCATION, 0L);
        curl_easy_setopt(curl, CURLOPT_NOSIGNAL, 1L);
        curl_easy_setopt(curl, CURLOPT_CONNECTTIMEOUT, 15L);
        curl_easy_setopt(curl, CURLOPT_TIMEOUT, 60L);
        curl_easy_setopt(curl, CURLOPT_HTTPHEADER, headers);
        curl_easy_setopt(curl, CURLOPT_WRITEFUNCTION, appendData);
        curl_easy_setopt(curl, CURLOPT_WRITEDATA, &buffer);
        if (uploading) {
            curl_easy_setopt(curl, CURLOPT_CUSTOMREQUEST, "PUT");
            curl_easy_setopt(curl, CURLOPT_POSTFIELDSIZE, (long)request.HTTPBody.length);
            curl_easy_setopt(curl, CURLOPT_COPYPOSTFIELDS, request.HTTPBody.bytes);
        }
        CURLcode result = curl_easy_perform(curl);
        if (result != CURLE_OK) {
            NSString *message = buffer.overflow ? @"同步文件不能超过 16 MiB。" :
                (result == CURLE_OPERATION_TIMEDOUT ? @"WebDAV 连接超时。" : @"连接 WebDAV 失败，请检查网络和服务器地址。");
            if (error) *error = [NSError errorWithDomain:@"LiveWatcher.WebDAV" code:result
                                                 userInfo:@{NSLocalizedDescriptionKey: message}];
            return nil;
        }

        long status = 0;
        curl_easy_getinfo(curl, CURLINFO_RESPONSE_CODE, &status);
        NSMutableDictionary *responseHeaders = [NSMutableDictionary dictionary];
        for (NSString *name in @[@"ETag", @"Last-Modified"]) {
            struct curl_header *field = NULL;
            if (curl_easy_header(curl, name.UTF8String, 0, CURLH_HEADER, -1, &field) == CURLHE_OK) {
                NSString *value = [NSString stringWithUTF8String:field->value];
                if (value && [value rangeOfCharacterFromSet:NSCharacterSet.newlineCharacterSet].location == NSNotFound) {
                    responseHeaders[name] = value;
                }
            }
        }
        return [[NSHTTPURLResponse alloc] initWithURL:url statusCode:status HTTPVersion:@"HTTP/1.1"
                                         headerFields:responseHeaders];
    } @finally {
        curl_easy_cleanup(curl);
        curl_slist_free_all(headers);
    }
}
@end
