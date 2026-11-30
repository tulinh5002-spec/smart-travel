package vn.smarttravel.review.service;

/** Review của một địa điểm vừa đổi (tạo/sửa/xoá/báo cáo); phát trong transaction, nghe sau commit. */
public record ReviewsChangedEvent(long placeId) {}
