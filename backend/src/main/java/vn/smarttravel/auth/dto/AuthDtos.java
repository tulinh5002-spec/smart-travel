package vn.smarttravel.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
        @NotBlank(message = "Email không được trống") @Email(message = "Email không hợp lệ")
        @Size(max = 254, message = "Email quá dài") String email,
        @NotBlank(message = "Mật khẩu không được trống")
        @Size(min = 8, message = "Mật khẩu tối thiểu 8 ký tự")
        @MaxUtf8Bytes(value = 72, message = "Mật khẩu quá dài (tối đa 72 byte, ký tự có dấu chiếm nhiều byte hơn)")
        String password,
        @NotBlank(message = "Tên hiển thị không được trống")
        @Size(max = 50, message = "Tên hiển thị tối đa 50 ký tự") String displayName) {}

    public record LoginRequest(
        @NotBlank(message = "Email không được trống") @Size(max = 254, message = "Email quá dài") String email,
        @NotBlank(message = "Mật khẩu không được trống")
        @MaxUtf8Bytes(value = 72, message = "Mật khẩu quá dài") String password) {}

    public record GoogleLoginRequest(
        @NotBlank(message = "Google credential không được trống")
        @Size(max = 8192, message = "Google credential quá dài") String credential) {}

    public record UserDto(long id, String email, String displayName, String role) {}

    public record AuthResponse(String accessToken, UserDto user) {}
}
