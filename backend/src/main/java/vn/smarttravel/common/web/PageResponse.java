package vn.smarttravel.common.web;

import java.util.List;

/** Phân trang theo docs/API.md: `{items, page, size, total}`. */
public record PageResponse<T>(List<T> items, int page, int size, long total) {}
