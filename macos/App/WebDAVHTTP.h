#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

@interface WebDAVHTTP : NSObject
+ (nullable NSHTTPURLResponse *)sendRequest:(NSURLRequest *)request
                                      body:(NSMutableData *)body
                                     limit:(NSUInteger)limit
                                     error:(NSError **)error NS_SWIFT_NAME(send(_:body:limit:));
@end

NS_ASSUME_NONNULL_END
