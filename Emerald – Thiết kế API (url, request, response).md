# Emerald – Thiết kế API (url, request, response)

Dựa trên mockup đã chốt 27/11/2026, emerald\_schema.sql và tài liệu Controller và endpoint. Cuối tài liệu có mục các điểm tôi suy ra hoặc đề xuất thêm để bạn duyệt.

## 0. Quy ước chung

- Base URL: `/api/v1`. Mọi request kèm `Authorization: Bearer <JWT>`. `/manager/**` yêu cầu role MANAGER, `/resident/**` yêu cầu role RESIDENT.
- Request và response là JSON, mỗi field một dòng, ngoại trừ các endpoint trả file hoặc được ghi rõ là plain text/không có nội dung. Giá trị trong ví dụ chỉ để minh họa kiểu dữ liệu (id thật là chuỗi UUID). Field nào không bắt buộc, có thể null hoặc có giới hạn độ dài được ghi ở mục Quy tắc ngay dưới ví dụ.
- Tên field camelCase. Tiền là số nguyên VND. Ngày `yyyy-MM-dd`, ngày giờ ISO-8601.
- Các response JSON thành công của API (trừ AuthController) được bọc bởi `BaseResponse`: dữ liệu nằm trong `data`; `meta.code` là HTTP status và `meta.message` là thông báo thành công do endpoint trả về. Các trường metadata tùy chọn khác có thể xuất hiện nếu được thiết lập.
- Danh sách phân trang: FE truyền `pageNumber` (bắt đầu từ 1, mặc định 1) và `pageSize` (mặc định 15, tối đa 100). Backend tự chuyển `pageNumber - 1` sang chỉ số trang nội bộ. Với các DTO danh sách hiện tại, `items`, `total`, `pageNumber`, `pageSize` nằm trong `data`. Tìm kiếm dùng `q`.
- Người thực hiện (created\_by, updated\_by, received\_by) lấy từ JWT, không nhận từ body. Nhóm `/resident/**` lấy căn hộ từ JWT, không nhận apartmentId.
- Thành công: GET 200, POST tạo mới 201, POST hành động 200 kèm đối tượng sau khi cập nhật, không có nội dung thì 204. Không có DELETE (xóa mềm).
- Lỗi do nghiệp vụ (`BusinessException`) và validation không bọc `BaseResponse`; `GlobalExceptionHandler` trả `ErrorResponse` gồm `message`, `systemMessage` (danh sách mã lỗi hoặc chi tiết validation) và `code` (HTTP status). Với các endpoint bên dưới, danh sách `Lỗi:` nêu HTTP status và nội dung tương ứng trong `systemMessage`.

HTTP 400 — validation:

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "fullName không được để trống"
  ],
  "code": 400
}
```

HTTP 401 — thông tin đăng nhập không hợp lệ:

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_CREDENTIALS"
  ],
  "code": 401
}
```

HTTP 409 — lỗi nghiệp vụ (404, 409 và 422 có cùng cấu trúc):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "APARTMENT_CODE_DUPLICATED"
  ],
  "code": 409
}
```

HTTP 500 — lỗi chưa được xử lý riêng:

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INTERNAL_SERVER_ERROR"
  ],
  "code": 500
}
```

- Không có message bundle nên `message` của lỗi nghiệp vụ và validation hiện dùng fallback `"System error, please try again later"`. JSON sai cú pháp hoặc query/path parameter sai kiểu hiện có thể rơi vào handler tổng quát và trả 500.
- Lỗi 401/403 do JWT thiếu/sai hoặc không đủ role bị Spring Security xử lý trước controller; hiện không có handler tùy chỉnh cho trường hợp này nên response không đảm bảo theo `ErrorResponse` ở trên.
- Mã HTTP thường dùng: 400 validation, 401 chưa đăng nhập, 403 sai role, 404 không thấy, 409 trùng hoặc sai trạng thái, 422 vi phạm quy tắc nghiệp vụ. Danh sách mã lỗi ở mục 12.

- CCCD luôn trả dạng che (`nationalIdMasked`, ví dụ 012\*\*\*\*\*789). Số điện thoại trả đầy đủ cho BQL.

## 1. Enum

- `ApartmentStatus`: OCCUPIED | VACANT | REPAIRING
- `ResidencyRole`: HEAD | MEMBER
- `Relation`: SPOUSE | CHILD | PARENT | SIBLING | OTHER
- `EndReason`: MOVED\_OUT | MOVED\_APARTMENT | OTHER
- `Gender`: MALE | FEMALE | OTHER
- `AccountStatus`: ACTIVE | LOCKED. Response có thêm NONE cho cư dân chưa có tài khoản (mọi thành viên)
- `VehicleType`: MOTORBIKE | CAR
- `VehicleStatus`: ACTIVE | REVOKED
- `FeeType`: MANAGEMENT | SERVICE | PARKING\_MOTORBIKE | PARKING\_CAR
- `InvoiceStatus`: PENDING | PAID | VOID. Field `displayStatus` thêm OVERDUE (PENDING có due\_date nhỏ hơn hôm nay)
- `VoidReason`: WRONG\_DATA | WRONG\_APARTMENT | OTHER
- `IncidentStatus`: NEW | ACKNOWLEDGED | IN\_PROGRESS | CLOSED | CANCELLED
- `IncidentChannel`: PORTAL | PHONE | IN\_PERSON | OTHER
- `CancelReason`: MISTAKE | DUPLICATE | OUT\_OF\_SCOPE | OTHER

## 2. Quy tắc tài khoản: chỉ chủ hộ có tài khoản

- Chỉ chủ hộ (residency role HEAD) có dòng `users` và đăng nhập được cổng cư dân. Thành viên (MEMBER) không có tài khoản, chỉ là hồ sơ.
- Vì vậy mọi endpoint `/resident/**` đều do chủ hộ gọi. Không cần field `isHead` và không có lỗi NOT\_HEAD như bản trước.
- Khi chủ hộ chuyển đi (move-out), service khóa tài khoản của chủ hộ cũ (status LOCKED, khóa luôn trên Keycloak). Chủ hộ mới được cấp tài khoản trong cùng giao dịch.
- Tài khoản mà không còn cư trú đang hoạt động gọi `/resident/**` nhận 403 NO\_ACTIVE\_RESIDENCY.
- `accountStatus` trong danh sách cư dân là NONE với mọi thành viên.

## AuthController

### POST /api/v1/auth/login

Màn hình: **Đăng nhập**. Endpoint công khai, không cần `Authorization`.

Request body:

```json
{
  "username": "resident",
  "password": "Tam@12345"
}
```

Response 200:

```json
{
  "access_token": "eyJhbGciOi...",
  "expires_in": 300,
  "refresh_expires_in": 1800,
  "refresh_token": "eyJhbGciOi...",
  "token_type": "Bearer",
  "scope": "openid profile email",
  "session_state": "e9e6f3db-..."
}
```

Quy tắc:

- `username` và `password` bắt buộc.
- Backend kiểm tra tài khoản trong `users`; tài khoản `LOCKED` không được đăng nhập.
- Response là map token trả trực tiếp từ Keycloak; tên và số lượng field có thể phụ thuộc cấu hình Keycloak.
- Sau đăng nhập thành công, client lưu `access_token` để gửi `Authorization: Bearer <access_token>` và lưu `refresh_token` để làm mới phiên.
- Sau khi Keycloak xác thực thành công, backend cập nhật `users.last_login_at` bằng thời điểm đăng nhập hiện tại.
- Lỗi: 401 `INVALID_CREDENTIALS` nếu username/password không hợp lệ hoặc tài khoản bị khóa; 502 `IDENTITY_PROVIDER_ERROR` nếu Keycloak không khả dụng. Controller hiện không kích hoạt Bean Validation cho request đăng nhập; lỗi JSON sai cú pháp có thể thành 500 như mục 0.

Response lỗi mẫu (HTTP 401, `INVALID_CREDENTIALS` — thông tin đăng nhập không hợp lệ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_CREDENTIALS"
  ],
  "code": 401
}
```

### POST /api/v1/auth/refresh

Dùng khi `access_token` hết hạn để cấp token mới. Endpoint công khai, không cần `Authorization`.

Request body:

```json
{
  "refreshToken": "eyJhbGciOi..."
}
```

Response 200:

```json
{
  "access_token": "eyJhbGciOi...",
  "expires_in": 300,
  "refresh_expires_in": 1800,
  "refresh_token": "eyJhbGciOi...",
  "token_type": "Bearer",
  "scope": "openid profile email",
  "session_state": "e9e6f3db-..."
}
```

Quy tắc:

- `refreshToken` bắt buộc.
- Backend gửi `refresh_token` sang Keycloak bằng grant type `refresh_token`.
- Response là map token trả trực tiếp từ Keycloak.
- Lỗi: 401 refresh token hết hạn hoặc không hợp lệ; 502 khi không gọi được dịch vụ xác thực.

Response lỗi mẫu (HTTP 401, `INVALID_REFRESH_TOKEN` — refresh token hết hạn hoặc không hợp lệ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_REFRESH_TOKEN"
  ],
  "code": 401
}
```

### POST /api/v1/auth/logout

Thu hồi phiên đăng nhập trên Keycloak bằng refresh token.

Request body:

```json
{
  "refreshToken": "eyJhbGciOi..."
}
```

Response 200: chuỗi plain text.

```text
Đăng xuất thành công!
```

Quy tắc:

- `refreshToken` bắt buộc.
- Nếu refresh token đã hết hạn hoặc session đã đóng, Keycloak có thể trả 400 và backend vẫn coi như đăng xuất thành công.
- Lỗi: 400 thiếu refresh token; 502 khi không gọi được dịch vụ xác thực.

Response lỗi mẫu khi thiếu refresh token (HTTP 400):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "Refresh Token không được để trống"
  ],
  "code": 400
}
```

Response lỗi mẫu khi không gọi được Keycloak (HTTP 502, `IDENTITY_PROVIDER_ERROR`):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "IDENTITY_PROVIDER_ERROR"
  ],
  "code": 502
}
```

Ghi chú: `AuthController` hiện trả dữ liệu thô của Keycloak và chuỗi text, không bọc `BaseResponse`; các endpoint `/me`, `/manager/**`, `/resident/**` dùng quy ước chung ở mục 0.

## 3. Endpoint dùng chung

### 3.1 GET /me

Màn hình: **Đổi mật khẩu lần đầu** (đọc `mustChangePassword` để biết có phải chuyển sang màn này sau khi đăng nhập không). Thanh header của mọi màn BQL ("Ban quản lý · Trần Văn Q") và cư dân ("Nguyễn Văn An · A-1205"). `role` cho frontend chọn giao diện BQL hay cư dân.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy thông tin người dùng thành công"
  },
  "data": {
    "role": "RESIDENT",
    "fullName": "Nguyễn Văn An",
    "mustChangePassword": false,
    "apartmentCode": "A-1205"
  }
}
```

Quy tắc: `apartmentCode` là null với tài khoản MANAGER. Tài khoản LOCKED đã bị Keycloak chặn đăng nhập nên không cần trả `status`. Tên đăng nhập lấy từ `account.username` trong `GET /resident/profile` (11.2), thời điểm đăng nhập gần nhất lấy từ `account.lastLoginAt` trong 6.2.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 3.2 POST /me/change-password

Dùng cho màn Đổi mật khẩu lần đầu và nút Đổi mật khẩu ở Hồ sơ của tôi. Đổi trên Keycloak, thành công thì đặt `must_change_password = false`.

Request body:

```json
{
  "currentPassword": "Tam@12345",
  "newPassword": "MatKhauMoi@2026"
}
```

Response 204, không có nội dung.

Lỗi: 422 WRONG\_CURRENT\_PASSWORD, 422 WEAK\_PASSWORD, 422 SAME\_PASSWORD.


Response lỗi mẫu (HTTP 422, `WRONG_CURRENT_PASSWORD` — mật khẩu hiện tại không đúng):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "WRONG_CURRENT_PASSWORD"
  ],
  "code": 422
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 3.3 GET /towers

Dùng cho ô lọc Tất cả tòa và form Thêm căn hộ. Không phân trang.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách tòa nhà thành công"
  },
  "data": {
    "items": [
      {
        "id": "twr_a",
        "code": "A",
        "name": "Tòa A"
      }
    ]
  }
}
```


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

## 4. DashboardController

### 4.1 GET /manager/dashboard

Một lần trả đủ dữ liệu cho màn Tổng quan. Kỳ hiện tại là kỳ phát hành gần nhất.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy dữ liệu tổng quan thành công"
  },
  "data": {
    "period": {
      "id": "per_202611",
      "year": 2026,
      "month": 11
    },
    "occupancy": {
      "occupied": 172,
      "total": 200,
      "rate": 86.0
    },
    "collection": {
      "collectedAmount": 412500000,
      "totalAmount": 689000000,
      "rate": 59.9
    },
    "overdueApartments": 7,
    "incidents": {
      "needHandling": 9,
      "new": 3,
      "acknowledged": 4,
      "inProgress": 2
    },
    "todo": {
      "pendingInvoices": 64,
      "overdueInvoices": 7,
      "unacknowledgedIncidents": 3
    },
    "latestIncidents": [
      {
        "id": "inc_01",
        "title": "Thang máy số 2 kêu to",
        "area": "Thang máy số 2",
        "apartmentCode": "A-1205",
        "status": "NEW",
        "createdAt": "2026-11-27T07:40:00+07:00"
      }
    ],
    "recentInvoices": [
      {
        "id": "inv_01",
        "apartmentCode": "A-1205",
        "recipientName": "Nguyễn Văn An",
        "totalAmount": 3450000,
        "displayStatus": "PENDING",
        "dueDate": "2026-12-10"
      }
    ]
  }
}
```

Quy tắc:

- `rate` là phần trăm 0 đến 100, làm tròn một chữ số thập phân. `period` là null nếu chưa phát hành kỳ nào.
- `occupancy.occupied` là số căn OCCUPIED, `total` là tổng số căn chưa xóa.
- `collection.collectedAmount` là tổng hóa đơn PAID của kỳ, `totalAmount` là tổng hóa đơn không VOID của kỳ.
- `overdueApartments` là số căn có ít nhất một hóa đơn displayStatus OVERDUE.
- `needHandling` = new + acknowledged + inProgress. `unacknowledgedIncidents` = new.
- `pendingInvoices` là PENDING chưa quá hạn, `overdueInvoices` là PENDING quá hạn (cùng định nghĩa với `/manager/invoices/summary`).
- `latestIncidents` tối đa 3 dòng; `recentInvoices` tối đa 6 hóa đơn, sắp xếp created\_at giảm dần.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

## 5. ApartmentController

### 5.1 GET /manager/apartments

Query: `q` (mã căn, tên chủ hộ), `towerId`, `status`, `hasHead` (true hoặc false, dùng cho ô Căn hộ chưa có chủ hộ khi thêm chủ hộ), `pageNumber`, `pageSize`.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách căn hộ thành công"
  },
  "data": {
    "items": [
      {
        "id": "apt_01",
        "code": "A-1205",
        "tower": {
          "id": "twr_a",
          "code": "A",
          "name": "Tòa A"
        },
        "floor": 12,
        "areaM2": 72.5,
        "status": "OCCUPIED",
        "head": {
          "residentId": "res_01",
          "fullName": "Nguyễn Văn An",
          "phone": "0901234567"
        },
        "debtAmount": 3450000,
        "overdueInvoiceCount": 0
      }
    ],
    "total": 200,
    "pageNumber": 1,
    "pageSize": 15
  }
}
```

Quy tắc: `head` là null nếu căn chưa có chủ hộ. `debtAmount` là tổng `total_amount` các hóa đơn PENDING của căn (gồm cả quá hạn).


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 5.2 POST /manager/apartments

Trạng thái ban đầu VACANT. Mã căn phải duy nhất.

Request body:

```json
{
  "towerId": "twr_a",
  "code": "A-1205",
  "floor": 12,
  "areaM2": 72.5,
  "bedrooms": 2,
  "bathrooms": 2
}
```

Response 201: cùng dạng 5.3, với `status` là VACANT, `head` là null.

Lỗi: 404 TOWER\_NOT\_FOUND, 409 APARTMENT\_CODE\_DUPLICATED, 400 VALIDATION\_ERROR (areaM2 phải lớn hơn 0).


Response lỗi mẫu (HTTP 404, `TOWER_NOT_FOUND` — không tìm thấy tòa nhà):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "TOWER_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 5.3 GET /manager/apartments/{id}

Tab Tổng quan: thông tin căn, chủ hộ hiện tại, công nợ và lịch sử cư trú.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy thông tin căn hộ thành công"
  },
  "data": {
    "id": "apt_01",
    "code": "A-1205",
    "tower": {
      "id": "twr_a",
      "code": "A",
      "name": "Tòa A"
    },
    "floor": 12,
    "areaM2": 72.5,
    "bedrooms": 2,
    "bathrooms": 2,
    "status": "OCCUPIED",
    "serviceTierName": "Mức 2",
    "head": {
      "residentId": "res_01",
      "fullName": "Nguyễn Văn An",
      "phone": "0901234567",
      "since": "2024-03-01"
    },
    "occupantCount": 4,
    "debt": {
      "totalAmount": 3450000,
      "pendingInvoiceCount": 1,
      "overdueInvoiceCount": 0,
      "overdueAmount": 0
    },
    "residencyHistory": [
      {
        "residencyId": "rsd_01",
        "resident": {
          "id": "res_01",
          "fullName": "Nguyễn Văn An"
        },
        "role": "HEAD",
        "relation": null,
        "startDate": "2024-03-01",
        "endDate": null,
        "endReason": null
      }
    ]
  }
}
```

Quy tắc: `serviceTierName` là mức dịch vụ theo diện tích căn từ biểu giá đang hiệu lực. `residencyHistory` sắp xếp `startDate` giảm dần. Lỗi: 404 APARTMENT\_NOT\_FOUND.


Response lỗi mẫu (HTTP 404, `APARTMENT_NOT_FOUND` — không tìm thấy căn hộ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "APARTMENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 5.4 GET /manager/apartments/{id}/residencies

Tab Cư trú. Query: `current` (true thì chỉ lấy người đang cư trú, tức end\_date IS NULL). Không phân trang.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách cư trú thành công"
  },
  "data": {
    "items": [
      {
        "residencyId": "rsd_02",
        "resident": {
          "id": "res_02",
          "fullName": "Nguyễn Thị Hoa",
          "birthDate": "1990-05-12",
          "gender": "FEMALE",
          "phone": null,
          "hasAccount": false
        },
        "role": "MEMBER",
        "relation": "SPOUSE",
        "startDate": "2024-03-01",
        "endDate": null,
        "endReason": null
      }
    ]
  }
}
```


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 5.5 GET /manager/apartments/{id}/vehicles

Tab Phương tiện. Query: `status` (mặc định ACTIVE, truyền ALL để lấy cả thẻ đã thu hồi).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách phương tiện thành công"
  },
  "data": {
    "quotas": [
      {
        "type": "MOTORBIKE",
        "max": 3,
        "used": 2
      },
      {
        "type": "CAR",
        "max": 1,
        "used": 0
      }
    ],
    "parkingFee": {
      "motorbike": {
        "count": 2,
        "unitAmount": 100000,
        "amount": 200000
      },
      "car": {
        "count": 0,
        "unitAmount": 1200000,
        "amount": 0
      },
      "totalAmount": 200000
    },
    "items": [
      {
        "id": "veh_01",
        "type": "MOTORBIKE",
        "plateNumber": "29B1-123.45",
        "cardNumber": "MB-000123",
        "user": {
          "id": "res_01",
          "fullName": "Nguyễn Văn An"
        },
        "issuedAt": "2024-03-05",
        "revokedAt": null,
        "status": "ACTIVE"
      }
    ]
  }
}
```

Quy tắc: `used` là số xe ACTIVE của căn theo loại. `parkingFee` là phí gửi xe tháng này, tính theo số xe ACTIVE và đơn giá đang hiệu lực.

Tab Hóa đơn và tab Sự cố của căn hộ dùng lại `GET /manager/invoices?apartmentId=` và `GET /manager/incidents?apartmentId=`.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

## 6. ResidentController

### 6.1 GET /manager/residents

Query: `q` (họ tên, số điện thoại), `towerId`, `residing` (mặc định true, chỉ lấy người đang cư trú; false để gồm cả người đã chuyển đi), `pageNumber`, `pageSize`.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách cư dân thành công"
  },
  "data": {
    "items": [
      {
        "id": "res_02",
        "fullName": "Nguyễn Thị Hoa",
        "phone": null,
        "apartment": {
          "id": "apt_01",
          "code": "A-1205",
          "towerCode": "A",
          "towerName": "Tòa A"
        },
        "role": "MEMBER",
        "relation": "SPOUSE",
        "accountStatus": "NONE"
      }
    ],
    "total": 410,
    "pageNumber": 1,
    "pageSize": 15
  }
}
```

Quy tắc:

- `relation` là quan hệ với chủ hộ, null nếu là chủ hộ. `apartment` và `role` lấy từ cư trú đang hoạt động, null nếu đã chuyển đi.
- `accountStatus` là NONE với mọi thành viên, chỉ chủ hộ mới là ACTIVE hoặc LOCKED.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 6.2 GET /manager/residents/{id}

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy thông tin cư dân thành công"
  },
  "data": {
    "id": "res_01",
    "fullName": "Nguyễn Văn An",
    "birthDate": "1985-09-20",
    "gender": "MALE",
    "phone": "0901234567",
    "email": "an.nguyen@example.com",
    "nationalIdMasked": "012*****789",
    "account": {
      "userId": "usr_01",
      "username": "0901234567",
      "status": "ACTIVE",
      "mustChangePassword": false,
      "createdAt": "2024-03-01T09:00:00+07:00",
      "lastLoginAt": "2026-11-27T08:15:00+07:00"
    },
    "currentResidency": {
      "residencyId": "rsd_01",
      "apartment": {
        "id": "apt_01",
        "code": "A-1205",
        "towerCode": "A",
        "towerName": "Tòa A"
      },
      "role": "HEAD",
      "relation": null,
      "startDate": "2024-03-01",
      "housemates": [
        {
          "id": "res_02",
          "fullName": "Nguyễn Thị Hoa",
          "relation": "SPOUSE"
        }
      ]
    },
    "residencyHistory": [
      {
        "residencyId": "rsd_01",
        "apartment": {
          "id": "apt_01",
          "code": "A-1205",
          "towerCode": "A",
          "towerName": "Tòa A"
        },
        "role": "HEAD",
        "relation": null,
        "startDate": "2024-03-01",
        "endDate": null,
        "endReason": null
      }
    ]
  }
}
```

Quy tắc: `account` là null với thành viên. `currentResidency` là null nếu đã chuyển đi. Lỗi: 404 RESIDENT\_NOT\_FOUND.


Response lỗi mẫu (HTTP 404, `RESIDENT_NOT_FOUND` — không tìm thấy cư dân):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 6.3 POST /manager/residents/heads

Màn Thêm chủ hộ. Một giao dịch: tạo `residents`, tạo `residencies` role HEAD, tạo `users` (role RESIDENT, must\_change\_password = true), tạo user trên Keycloak, đặt căn OCCUPIED.

Request body:

```json
{
  "fullName": "Nguyễn Văn An",
  "birthDate": "1985-09-20",
  "gender": "MALE",
  "phone": "0901234567",
  "email": "an.nguyen@example.com",
  "nationalId": "012345678789",
  "apartmentId": "apt_01",
  "startDate": "2024-03-01",
  "username": "0901234567",
  "temporaryPassword": "Tam@12345"
}
```

Response 201:

```json
{
  "meta": {
    "code": 201,
    "message": "Tạo chủ hộ thành công"
  },
  "data": {
    "residentId": "res_01",
    "residencyId": "rsd_01",
    "userId": "usr_01",
    "username": "0901234567",
    "apartmentId": "apt_01",
    "apartmentStatus": "OCCUPIED"
  }
}
```

Quy tắc:

- Bắt buộc: `fullName`, `apartmentId`, `startDate`, `username` (tối đa 20 ký tự, thường là số điện thoại), `temporaryPassword`. Các field còn lại không bắt buộc.
- Lỗi: 404 APARTMENT\_NOT\_FOUND, 409 APARTMENT\_ALREADY\_HAS\_HEAD, 409 USERNAME\_DUPLICATED, 409 RESIDENT\_ALREADY\_RESIDING, 422 WEAK\_PASSWORD, 422 APARTMENT\_REPAIRING, 502 IDENTITY\_PROVIDER\_ERROR.
- Tạo user trên Keycloak lỗi thì rollback toàn bộ giao dịch DB và trả 502.


Response lỗi mẫu (HTTP 404, `APARTMENT_NOT_FOUND` — không tìm thấy căn hộ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "APARTMENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 6.4 PUT /manager/residents/{id}

Màn Chỉnh sửa hồ sơ. Gửi toàn bộ field cho phép sửa.

Request body:

```json
{
  "fullName": "Nguyễn Văn An",
  "birthDate": "1985-09-20",
  "gender": "MALE",
  "phone": "0901234567",
  "email": "an.nguyen@example.com",
  "nationalId": null
}
```

Response 200: cùng dạng 6.2.

Quy tắc: chỉ `fullName` bắt buộc. `nationalId` là null hoặc bỏ trống nghĩa là giữ nguyên CCCD hiện có (vì response chỉ trả dạng che). Lỗi: 404 RESIDENT\_NOT\_FOUND, 400 VALIDATION\_ERROR.


Response lỗi mẫu (HTTP 404, `RESIDENT_NOT_FOUND` — không tìm thấy cư dân):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 6.5 POST /manager/residents/{id}/account/reset-password

Đặt lại mật khẩu trên Keycloak và đặt `must_change_password = true`. Không gửi `temporaryPassword` thì backend tự sinh và trả lại đúng một lần (không lưu, không ghi log).

Request body:

```json
{
  "temporaryPassword": "Tam@67890"
}
```

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Đặt lại mật khẩu thành công"
  },
  "data": {
    "userId": "usr_01",
    "temporaryPassword": "Tam@67890",
    "mustChangePassword": true
  }
}
```

Lỗi: 404 RESIDENT\_NOT\_FOUND, 422 NO\_ACCOUNT (thành viên không có tài khoản), 422 WEAK\_PASSWORD, 409 ACCOUNT\_LOCKED.


Response lỗi mẫu (HTTP 404, `RESIDENT_NOT_FOUND` — không tìm thấy cư dân):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 6.6 POST /manager/residents/{id}/account/lock

Đặt `users.status = LOCKED` và khóa user trên Keycloak. Không có body.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Khóa tài khoản cư dân thành công"
  },
  "data": {
    "userId": "usr_01",
    "status": "LOCKED"
  }
}
```

Lỗi: 404 RESIDENT\_NOT\_FOUND, 422 NO\_ACCOUNT, 409 ACCOUNT\_ALREADY\_LOCKED.


Response lỗi mẫu (HTTP 404, `RESIDENT_NOT_FOUND` — không tìm thấy cư dân):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 6.7 POST /manager/residencies/{residencyId}/move-out

Ghi nhận chuyển đi, dùng cho cả chủ hộ lẫn thành viên. Một giao dịch.

Request body:

```json
{
  "endDate": "2026-11-30",
  "endReason": "MOVED_OUT",
  "newHead": {
    "residentId": "res_02",
    "username": "0912345678",
    "temporaryPassword": "Tam@12345"
  },
  "vehicleActions": [
    {
      "vehicleId": "veh_01",
      "action": "TRANSFER",
      "transferToResidentId": "res_02"
    },
    {
      "vehicleId": "veh_02",
      "action": "REVOKE"
    }
  ]
}
```

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Ghi nhận cư dân chuyển đi thành công"
  },
  "data": {
    "residencyId": "rsd_01",
    "resident": {
      "id": "res_01",
      "fullName": "Nguyễn Văn An"
    },
    "endDate": "2026-11-30",
    "endReason": "MOVED_OUT",
    "apartment": {
      "id": "apt_01",
      "code": "A-1205",
      "status": "OCCUPIED"
    },
    "oldHeadAccountLocked": true,
    "newHead": {
      "residentId": "res_02",
      "residencyId": "rsd_02",
      "accountCreated": true,
      "username": "0912345678"
    },
    "vehicleResults": [
      {
        "vehicleId": "veh_01",
        "action": "TRANSFER",
        "transferToResidentId": "res_02"
      },
      {
        "vehicleId": "veh_02",
        "action": "REVOKE",
        "transferToResidentId": null
      }
    ]
  }
}
```

Quy tắc:

- `endDate`, `endReason` bắt buộc. `newHead` chỉ gửi khi người rời đi là chủ hộ và căn còn người ở; `newHead.username` và `temporaryPassword` bắt buộc vì thành viên chưa có tài khoản. `vehicleActions` cần một dòng cho mỗi thẻ xe ACTIVE của người rời đi. Response có `newHead` là null khi không đổi chủ hộ, `oldHeadAccountLocked` là false khi người rời đi là thành viên.
- 404 RESIDENCY\_NOT\_FOUND. 409 RESIDENCY\_ALREADY\_ENDED nếu đã có end\_date. 422 INVALID\_END\_DATE nếu endDate nhỏ hơn start\_date.
- Chủ hộ rời đi mà căn còn người ở: 422 NEW\_HEAD\_REQUIRED. `newHead.residentId` phải là thành viên đang ở cùng căn, không thì 422 NEW\_HEAD\_INVALID. Thiếu username hoặc temporaryPassword thì 422 NEW\_HEAD\_ACCOUNT\_REQUIRED. Trùng username thì 409 USERNAME\_DUPLICATED.
- Thiếu xử lý thẻ xe: 422 VEHICLE\_ACTION\_REQUIRED (details liệt kê vehicleId còn thiếu). `transferToResidentId` phải là người đang cư trú cùng căn và khác người rời đi, không thì 422 TRANSFER\_TARGET\_INVALID. Hành động xe không hợp lệ trả 422 VEHICLE\_ACTION\_INVALID.
- Sau xử lý: không còn ai cư trú thì căn chuyển VACANT, còn người thì giữ OCCUPIED.
- Chủ hộ rời đi: kết thúc cư trú chủ hộ cũ trước rồi mới đặt chủ hộ mới (khóa duy nhất một chủ hộ đang cư trú), đồng thời khóa tài khoản chủ hộ cũ.


Response lỗi mẫu (HTTP 404, `RESIDENCY_NOT_FOUND` — không tìm thấy bản ghi cư trú):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENCY_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

## 7. VehicleController

### 7.1 POST /manager/apartments/{apartmentId}/vehicles

Màn Thêm phương tiện. Biển số được chuẩn hóa (trim, viết hoa) trước khi lưu và so trùng.

Request body:

```json
{
  "type": "MOTORBIKE",
  "plateNumber": "29B1-123.45",
  "cardNumber": "MB-000123",
  "userResidentId": "res_01",
  "issuedAt": "2026-11-27"
}
```

Response 201:

```json
{
  "meta": {
    "code": 201,
    "message": "Thêm phương tiện thành công"
  },
  "data": {
    "id": "veh_01",
    "type": "MOTORBIKE",
    "plateNumber": "29B1-123.45",
    "cardNumber": "MB-000123",
    "user": {
      "id": "res_01",
      "fullName": "Nguyễn Văn An"
    },
    "issuedAt": "2026-11-27",
    "revokedAt": null,
    "status": "ACTIVE"
  }
}
```

Quy tắc:

- Bắt buộc: `type`, `plateNumber`, `cardNumber`, `userResidentId` (người đang cư trú tại căn). `issuedAt` không bắt buộc, mặc định hôm nay.
- Lỗi: 404 APARTMENT\_NOT\_FOUND, 422 USER\_NOT\_IN\_APARTMENT, 422 VEHICLE\_QUOTA\_EXCEEDED (details có type, max, used), 422 ISSUED\_AT\_IN\_FUTURE, 409 PLATE\_NUMBER\_DUPLICATED, 409 CARD\_NUMBER\_DUPLICATED, 500 VEHICLE\_QUOTA\_NOT\_CONFIGURED.
- Hai lỗi 409 chỉ xét trong các xe ACTIVE. DB có khóa duy nhất nên service phải bắt lỗi tranh chấp và trả 409.


Response lỗi mẫu (HTTP 404, `APARTMENT_NOT_FOUND` — không tìm thấy căn hộ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "APARTMENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 7.2 POST /manager/vehicles/{id}/revoke

Thu hồi thẻ (status = REVOKED, revoked\_at).

Request body:

```json
{
  "revokedAt": "2026-11-27"
}
```

Response 200: cùng dạng 7.1, với `status` là REVOKED và `revokedAt` có giá trị.

Quy tắc: `revokedAt` không bắt buộc, mặc định hôm nay; không được nhỏ hơn `issuedAt` và không ở tương lai. Lỗi: 404 VEHICLE\_NOT\_FOUND, 409 VEHICLE\_ALREADY\_REVOKED, 422 INVALID\_REVOKED\_DATE. Hóa đơn đã phát hành không đổi vì có bản chụp.


Response lỗi mẫu (HTTP 404, `VEHICLE_NOT_FOUND` — không tìm thấy phương tiện):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "VEHICLE_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

## 8. BillingController (kỳ thu phí)

### 8.1 GET /manager/billing-periods/available-months

Các tháng chưa có kỳ, cho ô chọn Tháng ở màn Tạo hóa đơn tháng.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách tháng chưa có kỳ thành công"
  },
  "data": {
    "defaultMonth": {
      "year": 2026,
      "month": 12
    },
    "items": [
      {
        "year": 2026,
        "month": 12,
        "label": "12/2026"
      },
      {
        "year": 2027,
        "month": 1,
        "label": "01/2027"
      }
    ]
  }
}
```

Quy tắc: `defaultMonth` là tháng kế sau kỳ gần nhất đã phát hành, null nếu chưa có kỳ nào (khi đó dùng tháng hiện tại). Phạm vi đề xuất: các tháng chưa có kỳ trong 12 tháng gần nhất, cộng tháng hiện tại và tháng kế sau.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 8.2 GET /manager/billing-periods/preview?year=&month=

Xem trước trước khi phát hành, không ghi dữ liệu. `year` và `month` là query bắt buộc. Query thêm: `q` (mã căn), `towerId`, `pageNumber`, `pageSize`. Các số tổng là của toàn kỳ, không phụ thuộc bộ lọc hay trang.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Xem trước kỳ hóa đơn thành công"
  },
  "data": {
    "year": 2026,
    "month": 12,
    "invoiceCount": 172,
    "skippedVacantCount": 28,
    "totalAmount": 593400000,
    "warnings": [
      {
        "apartmentCode": "B-0305",
        "code": "NO_ACTIVE_HEAD",
        "message": "Căn không có chủ hộ đang cư trú, sẽ bị bỏ qua"
      }
    ],
    "apartments": {
      "items": [
        {
          "apartmentId": "apt_01",
          "code": "A-1205",
          "towerCode": "A",
          "areaM2": 72.5,
          "serviceTierName": "Mức 2",
          "apartmentStatus": "OCCUPIED",
          "recipientName": "Nguyễn Văn An",
          "items": [
            {
              "feeType": "MANAGEMENT",
              "description": "Phí quản lý",
              "quantity": 1,
              "unitAmount": 1200000,
              "amount": 1200000
            },
            {
              "feeType": "SERVICE",
              "description": "Mức 2 (căn 72.5 m²)",
              "quantity": 1,
              "unitAmount": 2050000,
              "amount": 2050000
            },
            {
              "feeType": "PARKING_MOTORBIKE",
              "description": "2 xe máy",
              "quantity": 2,
              "unitAmount": 100000,
              "amount": 200000
            }
          ],
          "totalAmount": 3450000
        }
      ],
      "total": 172,
      "pageNumber": 1,
      "pageSize": 15
    }
  }
}
```

Quy tắc: `warnings` dùng cho căn sẽ bị bỏ qua dù không VACANT (ví dụ đang sửa chữa mà không có chủ hộ, mã NO\_ACTIVE\_HEAD). Lỗi: 409 PERIOD\_ALREADY\_EXISTS, 422 TARIFF\_NOT\_CONFIGURED, 400 VALIDATION\_ERROR.


Response lỗi mẫu (HTTP 409, `PERIOD_ALREADY_EXISTS` — kỳ hóa đơn đã tồn tại):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "PERIOD_ALREADY_EXISTS"
  ],
  "code": 409
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 8.3 GET /manager/fee-tariffs/current

Thẻ Đơn giá áp dụng. Lấy các biểu giá có `effective_from` nhỏ hơn hoặc bằng hôm nay và (`effective_to` null hoặc lớn hơn hoặc bằng hôm nay).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy biểu giá hiện tại thành công"
  },
  "data": {
    "asOf": "2026-11-27",
    "management": {
      "tariffId": "trf_01",
      "amount": 1200000
    },
    "serviceTiers": [
      {
        "tariffId": "trf_02",
        "tierName": "Mức 1",
        "minAreaM2": 0,
        "maxAreaM2": 60,
        "amount": 1500000
      },
      {
        "tariffId": "trf_03",
        "tierName": "Mức 2",
        "minAreaM2": 60,
        "maxAreaM2": null,
        "amount": 2050000
      }
    ],
    "parkingMotorbike": {
      "tariffId": "trf_04",
      "amount": 100000
    },
    "parkingCar": {
      "tariffId": "trf_05",
      "amount": 1200000
    },
    "vehicleQuotas": [
      {
        "type": "MOTORBIKE",
        "maxPerApartment": 3
      },
      {
        "type": "CAR",
        "maxPerApartment": 1
      }
    ]
  }
}
```

Quy tắc: mỗi nhóm phí là null nếu chưa có biểu giá hiệu lực. `maxAreaM2` là null nghĩa là không giới hạn.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 8.4 POST /manager/billing-periods

Phát hành kỳ. Một giao dịch. Kỳ chỉ được tạo lúc phát hành nên `created_at`, `created_by` của kỳ chính là thời điểm và người phát hành.

Request body:

```json
{
  "year": 2026,
  "month": 12,
  "dueDate": "2026-12-10"
}
```

Response 201:

```json
{
  "meta": {
    "code": 201,
    "message": "Phát hành kỳ hóa đơn thành công"
  },
  "data": {
    "periodId": "per_202612",
    "year": 2026,
    "month": 12,
    "dueDate": "2026-12-10",
    "issuedInvoiceCount": 172,
    "skippedVacantCount": 28,
    "totalAmount": 593400000,
    "issuedAt": "2026-11-28T09:00:00+07:00",
    "issuedBy": "Trần Thị Bình"
  }
}
```

Lỗi: 409 PERIOD\_ALREADY\_EXISTS, 422 INVALID\_DUE\_DATE (dueDate nhỏ hơn hôm nay), 422 TARIFF\_NOT\_CONFIGURED (thiếu phí quản lý, hoặc có căn không rơi vào mức dịch vụ nào).

Việc service làm cho mỗi căn không VACANT và có chủ hộ đang cư trú:

- Ghi bản chụp vào `invoices`: `recipient_resident_id`, `recipient_name` (chủ hộ), `area_m2`, `service_tier_name`, `due_date` bằng dueDate, `status` PENDING.
- Tạo `invoice_items`: MANAGEMENT (số lượng 1), SERVICE (số lượng 1, chọn mức theo `min_area_m2 <= area < max_area_m2`), PARKING\_MOTORBIKE và PARKING\_CAR (số lượng là số xe ACTIVE lúc phát hành, bỏ dòng nếu bằng 0).
- `amount = quantity * unitAmount`, `total_amount` là tổng các dòng. Mỗi dòng lưu `tariff_id`.


Response lỗi mẫu (HTTP 409, `PERIOD_ALREADY_EXISTS` — kỳ hóa đơn đã tồn tại):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "PERIOD_ALREADY_EXISTS"
  ],
  "code": 409
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

## 9. InvoiceController

Dùng chung dạng `InvoiceDetail` (mục 9.3) cho mọi response trả về một hóa đơn.

### 9.1 GET /manager/invoices

Màn hình: **Hóa đơn – Danh sách** (bảng, ô lọc tháng, tòa, trạng thái, ô tìm kiếm). **Căn hộ – Hóa đơn** (tab hóa đơn của căn, gọi kèm `apartmentId`).

Query: `periodId` hoặc `year` + `month`, `towerId`, `apartmentId`, `status` (PENDING | PAID | VOID | OVERDUE), `q` (mã căn, tên chủ hộ), `pageNumber`, `pageSize`. Đọc từ view `v_invoices`.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách hóa đơn thành công"
  },
  "data": {
    "items": [
      {
        "id": "inv_01",
        "period": {
          "id": "per_202611",
          "year": 2026,
          "month": 11
        },
        "apartment": {
          "id": "apt_01",
          "code": "A-1205",
          "towerCode": "A"
        },
        "recipientName": "Nguyễn Văn An",
        "totalAmount": 3450000,
        "dueDate": "2026-12-10",
        "status": "PENDING",
        "displayStatus": "PENDING",
        "paidOn": null
      }
    ],
    "total": 190,
    "pageNumber": 1,
    "pageSize": 15
  }
}
```

Quy tắc:

- Cột Chủ hộ hiển thị `recipientName` (bản chụp lúc phát hành). Cột Trạng thái hiển thị `displayStatus`.
- Nút Ghi nhận thanh toán trên dòng chỉ hiện khi `status` là PENDING (gồm cả dòng quá hạn).
- Lọc `status=OVERDUE` nghĩa là `status = PENDING` và `dueDate` nhỏ hơn hôm nay.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 9.2 GET /manager/invoices/summary

Màn hình: **Hóa đơn – Danh sách**, bốn ô đếm ở đầu danh sách (Tổng hóa đơn, Đã thanh toán, Chờ thanh toán, Quá hạn).

Query: `periodId` hoặc `year` + `month`, `towerId` (cùng bộ lọc với danh sách, không có `status`, `q`).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy tổng quan hóa đơn thành công"
  },
  "data": {
    "total": 190,
    "paid": 146,
    "pending": 30,
    "overdue": 14,
    "void": 2
  }
}
```

Quy tắc: `total` = `paid` + `pending` + `overdue`, không tính hóa đơn VOID (khớp mockup 146 + 30 + 14 = 190). `pending` là PENDING chưa quá hạn, `overdue` là PENDING quá hạn, cùng định nghĩa với Tổng quan. `void` chỉ để tham khảo, mockup không hiển thị.

### 9.2.1 GET /manager/invoices/monthly-summary

Màn hình: bảng **Thống kê theo tháng**.

Query tùy chọn: `year` (mặc định năm hiện tại). Trả đủ 12 tháng; tháng chưa có hóa đơn sẽ có các chỉ số bằng 0.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy thống kê hóa đơn theo tháng thành công"
  },
  "data": {
    "year": 2026,
    "months": [
      {
        "month": 1,
        "total": 175,
        "paid": 172,
        "pending": 2,
        "overdue": 1,
        "collectionRate": 98.3
      },
      {
        "month": 2,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 3,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 4,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 5,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 6,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 7,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 8,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 9,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 10,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 11,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      },
      {
        "month": 12,
        "total": 0,
        "paid": 0,
        "pending": 0,
        "overdue": 0,
        "collectionRate": 0.0
      }
    ]
  }
}
```

Quy tắc: `total` không tính hóa đơn VOID; `pending` là PENDING chưa quá hạn, `overdue` là PENDING quá hạn. `collectionRate` = `paid / total * 100`, làm tròn một chữ số thập phân; nếu `total` bằng 0 thì bằng 0.


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 9.3 GET /manager/invoices/{id}

Màn hình: **Hóa đơn – Chi tiết và ghi nhận thanh toán** (hóa đơn PENDING), **Hóa đơn – Chi tiết (đã thanh toán)** (hóa đơn PAID), **Hóa đơn – Hủy** (lấy tiêu đề "Hóa đơn tháng 11 · A-1205").

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy chi tiết hóa đơn thành công"
  },
  "data": {
    "id": "inv_01",
    "period": {
      "id": "per_202611",
      "year": 2026,
      "month": 11
    },
    "apartment": {
      "id": "apt_01",
      "code": "A-1205",
      "towerCode": "A",
      "towerName": "Tòa A"
    },
    "recipient": {
      "residentId": "res_01",
      "fullName": "Nguyễn Văn An"
    },
    "areaM2": 72.5,
    "serviceTierName": "Mức 2",
    "status": "PAID",
    "displayStatus": "PAID",
    "dueDate": "2026-12-10",
    "issuedAt": "2026-11-01T09:00:00+07:00",
    "items": [
      {
        "feeType": "MANAGEMENT",
        "description": "Phí quản lý",
        "quantity": 1,
        "unitAmount": 1200000,
        "amount": 1200000
      },
      {
        "feeType": "SERVICE",
        "description": "Mức 2 (căn 72.5 m²)",
        "quantity": 1,
        "unitAmount": 2050000,
        "amount": 2050000
      },
      {
        "feeType": "PARKING_MOTORBIKE",
        "description": "2 xe máy",
        "quantity": 2,
        "unitAmount": 100000,
        "amount": 200000
      }
    ],
    "totalAmount": 3450000,
    "payment": {
      "paidOn": "2026-11-26",
      "receivedBy": "Trần Văn Q",
      "note": "Nộp tại văn phòng Ban quản lý"
    },
    "void": null
  }
}
```

Quy tắc:

- `payment` chỉ có khi `status` là PAID, các trường hợp khác là null. Khối "Thông tin thanh toán" ở màn đã thanh toán dùng `payment`.
- `void` chỉ có khi `status` là VOID, dạng `{ "reason": "WRONG_DATA", "note": null, "voidedAt": "...", "voidedBy": "Trần Văn Q" }`, còn lại là null.
- Mockup gộp phí gửi xe thành một dòng ("2 xe máy, 1 ô tô"). Backend trả tách theo `feeType` (PARKING\_MOTORBIKE, PARKING\_CAR), frontend gộp hiển thị nếu muốn.
- Số tiền thu trên form thanh toán là `totalAmount`, chỉ đọc.
- Lỗi: 404 INVOICE\_NOT\_FOUND.


Response lỗi mẫu (HTTP 404, `INVOICE_NOT_FOUND` — không tìm thấy hóa đơn):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVOICE_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 9.4 POST /manager/invoices/{id}/pay

Màn hình: **Hóa đơn – Chi tiết và ghi nhận thanh toán** (nút Ghi nhận và in biên lai). Cũng gọi được từ dòng "Ghi nhận thanh toán" ở **Hóa đơn – Danh sách**. Sau khi thành công frontend gọi tiếp 9.6 với `type=receipt` để in biên lai.

Request body:

```json
{
  "paidOn": "2026-11-26",
  "note": "Nộp tại văn phòng Ban quản lý"
}
```

Response 200: dạng `InvoiceDetail` (9.3) với `status` PAID và `payment` có giá trị.

Quy tắc:

- Bắt buộc `paidOn` (không ở tương lai, không nhỏ hơn ngày phát hành). `note` không bắt buộc.
- Không nhận số tiền (cư dân nộp đủ cả hóa đơn). `received_by` lấy từ JWT.
- Lỗi: 404 INVOICE\_NOT\_FOUND, 409 INVOICE\_NOT\_PENDING, 422 INVALID\_PAID\_DATE.


Response lỗi mẫu (HTTP 404, `INVOICE_NOT_FOUND` — không tìm thấy hóa đơn):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVOICE_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 9.5 POST /manager/invoices/{id}/void

Màn hình: **Hóa đơn – Hủy** (hộp thoại Hủy hóa đơn, mở từ nút Hủy hóa đơn ở màn chi tiết).

Request body:

```json
{
  "reason": "WRONG_DATA",
  "note": "Sai số xe máy"
}
```

Response 200: dạng `InvoiceDetail` (9.3) với `status` VOID và `void` có giá trị.

Quy tắc:

- Bắt buộc `reason` (WRONG\_DATA | WRONG\_APARTMENT | OTHER). `note` không bắt buộc, bắt buộc khi `reason` là OTHER.
- Chỉ hủy khi PENDING. Sau khi hủy, hóa đơn không còn tính vào công nợ và có thể phát hành lại cho căn đó trong cùng kỳ.
- Lỗi: 404 INVOICE\_NOT\_FOUND, 409 INVOICE\_NOT\_PENDING, 422 VOID\_NOTE\_REQUIRED.


Response lỗi mẫu (HTTP 404, `INVOICE_NOT_FOUND` — không tìm thấy hóa đơn):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVOICE_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 9.6 GET /manager/invoices/{id}/print?type=invoice|receipt

Màn hình: **Hóa đơn – Chi tiết và ghi nhận thanh toán** (nút In hóa đơn), **Hóa đơn – Chi tiết (đã thanh toán)** (nút In hóa đơn, In biên lai).

Response 200: file PDF (`Content-Type: application/pdf`, `Content-Disposition: inline; filename="hoa-don-2026-11-A-1205.pdf"`). Không có JSON.

Quy tắc: `type=receipt` chỉ khi PAID. Lỗi: 404 INVOICE\_NOT\_FOUND, 422 RECEIPT\_NOT\_AVAILABLE (receipt mà chưa PAID), 422 INVOICE\_VOID (hóa đơn đã hủy), 500 PDF\_GENERATION\_FAILED.


Response lỗi mẫu (HTTP 404, `INVOICE_NOT_FOUND` — không tìm thấy hóa đơn):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVOICE_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 9.7 GET /manager/invoices/export

Màn hình: **Hóa đơn – Danh sách** (nút Xuất danh sách).

Query: cùng bộ lọc với 9.1 (`periodId` hoặc `year` + `month`, `towerId`, `apartmentId`, `status`, `q`), thêm `format` (xlsx | csv, mặc định xlsx). Không phân trang, xuất toàn bộ kết quả lọc.

Response 200: file (`Content-Disposition: attachment`). Cột đề xuất: Căn hộ, Tòa, Chủ hộ, Kỳ, Số tiền, Hạn thanh toán, Trạng thái, Ngày thu.

Lỗi: 500 EXPORT\_GENERATION\_FAILED nếu không tạo được tệp xuất.


Response lỗi mẫu (HTTP 500, `EXPORT_GENERATION_FAILED` — không tạo được tệp xuất hóa đơn):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "EXPORT_GENERATION_FAILED"
  ],
  "code": 500
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

## 10. IncidentController (BQL)

Dùng chung dạng `IncidentDetail` (mục 10.3) cho mọi response trả về một sự cố.

### 10.1 GET /manager/incidents

Màn hình: **Sự cố – Danh sách**. **Căn hộ – Sự cố** (tab sự cố của căn, gọi kèm `apartmentId`).

Query: `q` (tiêu đề, khu vực, tên người báo), `towerId`, `status` (NEW | ACKNOWLEDGED | IN\_PROGRESS | CLOSED | CANCELLED), `apartmentId`, `pageNumber`, `pageSize`. Sắp xếp `createdAt` giảm dần.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách sự cố thành công"
  },
  "data": {
    "items": [
      {
        "id": "inc_01",
        "title": "Đèn hành lang tầng 12 hỏng",
        "area": "Hành lang tầng 12",
        "tower": {
          "id": "twr_a",
          "code": "A",
          "name": "Tòa A"
        },
        "reporterName": "Nguyễn Thị E",
        "reporterApartmentCode": "A-1205",
        "channel": "PHONE",
        "assigneeName": "Lê Minh T",
        "status": "IN_PROGRESS",
        "cancelReason": null,
        "createdAt": "2026-11-24T08:10:00+07:00"
      }
    ],
    "total": 15,
    "pageNumber": 1,
    "pageSize": 15
  }
}
```

Quy tắc:

- Cột Yêu cầu: `title`. Cột Khu vực: "`tower.name` · `area`". Cột Người báo: "`reporterName` (`reporterApartmentCode`)". Cột Ngày gửi: `createdAt`.
- `channel` khác PORTAL thì hiện nhãn "BQL nhập hộ".
- `assigneeName` null thì hiện "Chưa phân công".
- `cancelReason` có giá trị khi CANCELLED, để hiện nhãn "Đã hủy · trùng yêu cầu".


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 10.2 GET /manager/incidents/summary

Màn hình: **Sự cố – Danh sách**, các ô đếm trạng thái ở đầu danh sách.

Query: `towerId` (không bắt buộc).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy tổng quan sự cố thành công"
  },
  "data": {
    "total": 15,
    "new": 3,
    "acknowledged": 2,
    "inProgress": 4,
    "closed": 5,
    "cancelled": 1
  }
}
```


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 10.3 GET /manager/incidents/{id}

Màn hình: **Sự cố – Chi tiết** ở cả năm trạng thái: Mới (có nút Tiếp nhận yêu cầu), Đã tiếp nhận (nhập người phụ trách, nút Bắt đầu xử lý), Đang xử lý (ghi chú kết quả, Hoàn thành, Quay lại Đã tiếp nhận), Đã đóng (chỉ xem), Đã hủy (chỉ xem, có khối Thông tin hủy). Khối Hủy yêu cầu hiện ở ba trạng thái đầu.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy chi tiết sự cố thành công"
  },
  "data": {
    "id": "inc_01",
    "title": "Đèn hành lang tầng 12 hỏng",
    "status": "IN_PROGRESS",
    "area": "Hành lang tầng 12",
    "tower": {
      "id": "twr_a",
      "code": "A",
      "name": "Tòa A"
    },
    "apartment": {
      "id": "apt_01",
      "code": "A-1205"
    },
    "reporter": {
      "residentId": "res_02",
      "fullName": "Nguyễn Thị E",
      "relation": "SPOUSE"
    },
    "channel": "PHONE",
    "assigneeName": "Lê Minh T",
    "description": "Đèn hành lang gần căn A-1201 không sáng từ vài ngày nay.",
    "attachments": [
      {
        "id": "att_01",
        "fileName": "hanh-lang.jpg",
        "url": "https://res.cloudinary.com/<cloud-name>/image/upload/v1763946600/incidents/2026/11/5d0c1e7a-3b4f-4c1e-9a52-0f6d8e21b7aa.jpg"
      }
    ],
    "timeline": [
      {
        "status": "NEW",
        "at": "2026-11-24T08:10:00+07:00",
        "actorName": null,
        "assigneeName": null,
        "note": null
      },
      {
        "status": "ACKNOWLEDGED",
        "at": "2026-11-24T09:00:00+07:00",
        "actorName": "Trần Văn Q",
        "assigneeName": null,
        "note": null
      },
      {
        "status": "IN_PROGRESS",
        "at": "2026-11-24T10:30:00+07:00",
        "actorName": "Trần Văn Q",
        "assigneeName": "Lê Minh T",
        "note": null
      }
    ],
    "resultNote": null,
    "cancellation": null,
    "allowedActions": [
      "COMPLETE",
      "REVERT",
      "CHANGE_ASSIGNEE",
      "CANCEL"
    ],
    "createdAt": "2026-11-24T08:10:00+07:00"
  }
}
```

Quy tắc:

- `reporter` là null khi BQL nhập hộ với người báo chọn "Khác (nhập tên)". Khi đó dùng `reporterName`. Để thống nhất, response luôn có thêm `reporterName` (tên hiển thị) và `reporterApartmentCode` giống 10.1, ví dụ trên rút gọn.
- Dòng "Đã gửi · 24/11 08:10" ở Tiến độ là event có `status` NEW. Các bước chưa tới (Đã tiếp nhận, Đang xử lý, Đã đóng) frontend tự vẽ mờ theo trạng thái hiện tại.
- Ảnh: frontend dùng `attachments[].url` để hiển thị trực tiếp, không cần gọi thêm endpoint nào.
- `resultNote` có giá trị khi CLOSED.
- `cancellation` có khi CANCELLED: `{ "reason": "DUPLICATE", "note": null, "cancelledBy": "MANAGER", "cancelledByName": "Trần Văn Q", "cancelledAt": "2026-11-21T10:00:00+07:00" }`. `cancelledBy` là MANAGER hoặc RESIDENT. Màn Đã hủy hiện "Lý do hủy" và "Hủy bởi: Ban quản lý".
- `allowedActions` gồm các giá trị ACKNOWLEDGE, START, CHANGE\_ASSIGNEE, COMPLETE, REVERT, CANCEL, tính từ bảng chuyển trạng thái. Danh sách rỗng khi CLOSED hoặc CANCELLED.
- Lỗi: 404 INCIDENT\_NOT\_FOUND.


Response lỗi mẫu (HTTP 404, `INCIDENT_NOT_FOUND` — không tìm thấy sự cố):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INCIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.4 POST /manager/incidents

Màn hình: **Sự cố – BQL tạo thay cư dân** (nút Tạo yêu cầu). Chỉ chọn căn hộ (danh sách từ `GET /manager/apartments`) và người báo từ `GET /manager/apartments/{id}/residencies?current=true` (gồm cả chủ hộ lẫn thành viên); không cần chọn tòa riêng. Ảnh gửi kèm ngay trong request này, không có bước tải ảnh riêng.

Request: `Content-Type: multipart/form-data`. Các phần (part):

| Part | Kiểu | Bắt buộc | Ví dụ |
|---|---|---|---|
| `apartmentId` | text | Có | `apt_01` |
| `reportedBy` | text | Một trong hai với `reporterName` | `res_02` |
| `reporterName` | text | Một trong hai với `reportedBy` | `Nguyễn Văn Khách` |
| `channel` | text | Có | `PHONE` |
| `area` | text | Có | `Hành lang tầng 12` |
| `title` | text | Có | `Đèn hành lang tầng 12 hỏng` |
| `description` | text | Không | `Đèn hành lang gần căn A-1201 không sáng từ vài ngày nay.` |
| `files` | file, gửi lặp nhiều lần | Không | `hanh-lang.jpg` |

Response 201: dạng `IncidentDetail` (10.3) với `status` ACKNOWLEDGED, `timeline` có hai dòng (NEW rồi ACKNOWLEDGED, cùng thời điểm), `attachments` có `url` của từng ảnh đã lưu.

Quy tắc:

- `channel` là PHONE | IN\_PERSON | OTHER. `reportedBy` phải là người đang cư trú tại căn. `reporterName` dùng khi chọn "Khác (nhập tên)". Tòa được xác định từ căn hộ nếu cần hiển thị.
- Ảnh: chỉ nhận image/jpeg, image/png, image/webp, tối đa 1 ảnh mỗi yêu cầu, ảnh tối đa 5 MB. Backend kiểm tra loại file thật bằng nội dung file, không chỉ dựa vào `Content-Type` hay đuôi file.
- Backend lưu ảnh lên Cloudinary trong thư mục `incidents/{yyyy}/{MM}` với public ID ngẫu nhiên, rồi lưu secure URL vào cột `storage_key` của `incident_attachments`. Nếu giao dịch DB lỗi thì backend cố gắng xóa các ảnh vừa tải lên.
- Lỗi: 404 APARTMENT\_NOT\_FOUND, 422 REPORTER\_REQUIRED, 422 REPORTER\_NOT\_IN\_APARTMENT, 422 FILE\_TYPE\_NOT\_ALLOWED, 422 FILE\_TOO\_LARGE, 422 TOO\_MANY\_FILES, 502 STORAGE\_ERROR.


Response lỗi mẫu (HTTP 404, `APARTMENT_NOT_FOUND` — không tìm thấy căn hộ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "APARTMENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.5 POST /manager/incidents/{id}/acknowledge

Màn hình: **Sự cố – Chi tiết (Mới)**, nút Tiếp nhận yêu cầu. Không có body.

Response 200: dạng `IncidentDetail`, `status` ACKNOWLEDGED. Lỗi: 404 INCIDENT\_NOT\_FOUND, 409 INVALID\_STATUS\_TRANSITION.


Response lỗi mẫu (HTTP 404, `INCIDENT_NOT_FOUND` — không tìm thấy sự cố):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INCIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.6 POST /manager/incidents/{id}/start

Màn hình: **Sự cố – Chi tiết (Đã tiếp nhận)**, ô Người phụ trách và nút Bắt đầu xử lý.

Request body:

```json
{
  "assigneeName": "Lê Minh T"
}
```

Response 200: dạng `IncidentDetail`, `status` IN\_PROGRESS. Lỗi: 404 INCIDENT\_NOT\_FOUND, 409 INVALID\_STATUS\_TRANSITION, 422 ASSIGNEE\_REQUIRED.


Response lỗi mẫu (HTTP 404, `INCIDENT_NOT_FOUND` — không tìm thấy sự cố):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INCIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.7 PATCH /manager/incidents/{id}/assignee

Màn hình: **Sự cố – Chi tiết (Đang xử lý)**, sửa Người phụ trách.

Request body:

```json
{
  "assigneeName": "Phạm Quang H"
}
```

Response 200: dạng `IncidentDetail`. Chỉ khi IN\_PROGRESS, không thì 409 INVALID\_STATUS\_TRANSITION. Lỗi: 422 ASSIGNEE\_REQUIRED.


Response lỗi mẫu (HTTP 409, `INVALID_STATUS_TRANSITION` — sự cố không thể chuyển sang trạng thái được yêu cầu):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_STATUS_TRANSITION"
  ],
  "code": 409
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.8 POST /manager/incidents/{id}/complete

Màn hình: **Sự cố – Chi tiết (Đang xử lý)**, ô Ghi chú kết quả xử lý và nút Hoàn thành.

Request body:

```json
{
  "note": "Đã thay bóng đèn mới."
}
```

Response 200: dạng `IncidentDetail`, `status` CLOSED; `resultNote` phản ánh ghi chú đã lưu hoặc null. Cư dân thấy `resultNote` ở màn chi tiết của họ.

Quy tắc: `note` không bắt buộc; có thể bỏ qua hoặc gửi null. Lỗi: 409 INVALID\_STATUS\_TRANSITION.


Response lỗi mẫu (HTTP 409, `INVALID_STATUS_TRANSITION` — sự cố không thể chuyển sang trạng thái được yêu cầu):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_STATUS_TRANSITION"
  ],
  "code": 409
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.9 POST /manager/incidents/{id}/revert

Màn hình: **Sự cố – Chi tiết (Đang xử lý)**, nút Quay lại Đã tiếp nhận. Không có body.

Response 200: dạng `IncidentDetail`, `status` ACKNOWLEDGED. Lỗi: 409 INVALID\_STATUS\_TRANSITION.


Response lỗi mẫu (HTTP 409, `INVALID_STATUS_TRANSITION` — sự cố không thể chuyển sang trạng thái được yêu cầu):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_STATUS_TRANSITION"
  ],
  "code": 409
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 10.10 POST /manager/incidents/{id}/cancel

Màn hình: **Sự cố – Chi tiết** ở trạng thái Mới, Đã tiếp nhận, Đang xử lý (khối Hủy yêu cầu).

Request body:

```json
{
  "cancelReason": "DUPLICATE",
  "note": "Trùng với yêu cầu ngày 19/11"
}
```

Response 200: dạng `IncidentDetail`, `status` CANCELLED, `cancellation` có giá trị.

Quy tắc: `cancelReason` bắt buộc (MISTAKE | DUPLICATE | OUT\_OF\_SCOPE | OTHER), `note` bắt buộc khi OTHER. Lỗi: 409 INVALID\_STATUS\_TRANSITION (đã CLOSED hoặc CANCELLED), 422 CANCEL\_NOTE\_REQUIRED.

Mỗi lần chuyển trạng thái (10.4 đến 10.10, trừ 10.7) ghi thêm một dòng `incident_events` gồm trạng thái mới, người phụ trách, ghi chú, người thực hiện (từ JWT).


Response lỗi mẫu (HTTP 409, `INVALID_STATUS_TRANSITION` — sự cố không thể chuyển sang trạng thái được yêu cầu):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVALID_STATUS_TRANSITION"
  ],
  "code": 409
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

## 11. ResidentPortalController (cổng cư dân)

Tất cả endpoint dưới đây do chủ hộ gọi, tự giới hạn theo căn của người đăng nhập (mục 2). Không có endpoint trả dữ liệu căn khác: truy cập hóa đơn hoặc sự cố không thuộc căn mình trả 404.

### 11.1 GET /resident/home

Màn hình: **Cổng cư dân – Trang chủ** (lời chào, thẻ hóa đơn tháng, thẻ Yêu cầu sự cố, bảng Lịch sử hóa đơn).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy trang chủ cư dân thành công"
  },
  "data": {
    "resident": {
      "fullName": "Nguyễn Văn An"
    },
    "apartment": {
      "id": "apt_01",
      "code": "A-1205",
      "towerName": "Tòa A"
    },
    "currentInvoice": {
      "id": "inv_01",
      "period": {
        "year": 2026,
        "month": 11
      },
      "totalAmount": 3450000,
      "dueDate": "2026-12-10",
      "displayStatus": "PENDING"
    },
    "openIncidents": [
      {
        "id": "inc_01",
        "title": "Đèn hành lang tầng 12 hỏng",
        "status": "IN_PROGRESS"
      }
    ],
    "recentInvoices": [
      {
        "id": "inv_01",
        "period": {
          "year": 2026,
          "month": 11
        },
        "totalAmount": 3450000,
        "dueDate": "2026-12-10",
        "displayStatus": "PENDING"
      }
    ]
  }
}
```

Quy tắc:

- `currentInvoice` là hóa đơn của kỳ phát hành gần nhất dành cho căn, không tính VOID, null nếu chưa có. Thẻ hiện "Chờ thanh toán" hoặc "Đã thanh toán" theo `displayStatus`.
- `openIncidents` là sự cố của căn ở trạng thái NEW, ACKNOWLEDGED, IN\_PROGRESS, mới nhất trước, tối đa 5.
- `recentInvoices` là tối đa 6 hóa đơn gần nhất, gồm các hóa đơn thuộc kỳ hiện tại nếu có, không tính VOID.
- Lỗi: 403 RESIDENT\_ACCOUNT\_NOT\_FOUND hoặc RESIDENT\_ACCOUNT\_HAS\_NO\_RESIDENCY; 404 APARTMENT\_NOT\_FOUND.


Response lỗi mẫu (HTTP 403, `RESIDENT_ACCOUNT_NOT_FOUND` — không tìm thấy hồ sơ cư dân gắn với tài khoản):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENT_ACCOUNT_NOT_FOUND"
  ],
  "code": 403
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 11.2 GET /resident/profile

Màn hình: **Cư dân – Hồ sơ của tôi** (chỉ đọc; nút Đổi mật khẩu dùng `POST /me/change-password`, nút Thêm thành viên mở màn Thêm thành viên).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy hồ sơ cư dân thành công"
  },
  "data": {
    "personal": {
      "fullName": "Nguyễn Văn An",
      "birthDate": "1985-09-20",
      "phone": "0901234567",
      "email": "an.nguyen@example.com",
      "nationalIdMasked": "012*****789"
    },
    "account": {
      "username": "0901234567"
    },
    "apartment": {
      "id": "apt_01",
      "code": "A-1205",
      "towerName": "Tòa A",
      "floor": 12,
      "areaM2": 72.5,
      "bedrooms": 2,
      "bathrooms": 2,
      "residingSince": "2024-03-01"
    },
    "housemates": [
      {
        "residentId": "res_02",
        "fullName": "Nguyễn Thị Hoa",
        "relation": "SPOUSE",
        "phone": "0912000456"
      }
    ],
    "vehicles": [
      {
        "id": "veh_01",
        "type": "MOTORBIKE",
        "plateNumber": "29B1-123.45",
        "cardNumber": "MB-000123"
      }
    ]
  }
}
```

Quy tắc: `housemates` là người cùng ở, không gồm chính chủ hộ. `vehicles` chỉ gồm xe ACTIVE của cả căn. Thông tin cá nhân chỉ đọc (muốn đổi phải liên hệ BQL).

Lỗi: 403 RESIDENT\_ACCOUNT\_NOT\_FOUND hoặc RESIDENT\_ACCOUNT\_HAS\_NO\_RESIDENCY; 404 RESIDENT\_NOT\_FOUND hoặc APARTMENT\_NOT\_FOUND.


Response lỗi mẫu (HTTP 403, `RESIDENT_ACCOUNT_NOT_FOUND` — không tìm thấy hồ sơ cư dân gắn với tài khoản):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "RESIDENT_ACCOUNT_NOT_FOUND"
  ],
  "code": 403
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 11.3 POST /resident/household-members

Màn hình: **Cư dân – Thêm thành viên**.

Request body:

```json
{
  "fullName": "Nguyễn Minh Khôi",
  "relation": "CHILD",
  "birthDate": "2015-06-01",
  "gender": "MALE",
  "phone": null,
  "nationalId": null
}
```

Response 201:

```json
{
  "meta": {
    "code": 201,
    "message": "Thêm thành viên thành công"
  },
  "data": {
    "residentId": "res_05",
    "residencyId": "rsd_05",
    "fullName": "Nguyễn Minh Khôi",
    "relation": "CHILD",
    "startDate": "2026-11-28"
  }
}
```

Quy tắc:

- Bắt buộc `fullName`, `relation` (SPOUSE | CHILD | PARENT | SIBLING | OTHER). `gender` (MALE | FEMALE | OTHER) và `nationalId` có thể null hoặc bỏ qua; các trường còn lại cũng không bắt buộc.
- Có hiệu lực ngay, không cần BQL duyệt. Tạo hồ sơ cư dân và cư trú MEMBER với `startDate` là hôm nay, không tạo tài khoản.
- Lỗi: 400 VALIDATION\_ERROR, 403 NO\_ACTIVE\_RESIDENCY, 409 RESIDENT\_ALREADY\_RESIDING (CCCD trùng với người đang cư trú ở căn khác).


Response lỗi mẫu (HTTP 400, `VALIDATION_ERROR` — request thiếu trường bắt buộc hoặc có giá trị không hợp lệ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "VALIDATION_ERROR"
  ],
  "code": 400
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 11.4 GET /resident/invoices

Màn hình: **Cư dân – Hóa đơn** (thẻ Cần thanh toán và bảng hóa đơn).

Query: `pageNumber`, `pageSize`. Không có hóa đơn VOID. Sắp xếp kỳ giảm dần.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách hóa đơn cư dân thành công"
  },
  "data": {
    "outstanding": {
      "invoiceCount": 1,
      "totalAmount": 3450000,
      "earliestDueDate": "2026-12-10",
      "invoiceId": "inv_01"
    },
    "items": [
      {
        "id": "inv_01",
        "period": {
          "year": 2026,
          "month": 11
        },
        "totalAmount": 3450000,
        "dueDate": "2026-12-10",
        "displayStatus": "PENDING",
        "paidOn": null
      }
    ],
    "total": 12,
    "pageNumber": 1,
    "pageSize": 15
  }
}
```

Quy tắc: `outstanding` là tổng các hóa đơn PENDING (gồm quá hạn) của căn, null khi không còn khoản nào. Thẻ "Cần thanh toán · hóa đơn tháng 11" lấy kỳ từ hóa đơn `invoiceId`. Cư dân không tự thanh toán trên hệ thống (nộp trực tiếp tại BQL).


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 11.5 GET /resident/invoices/{id} (đề xuất thêm)

Màn hình: nút **Xem chi tiết** ở **Cổng cư dân – Trang chủ** và **Cư dân – Hóa đơn**. Mockup có nút nhưng tài liệu controller chưa có endpoint (xem mục 14, điểm 4).

Response 200: cùng dạng `InvoiceDetail` (9.3), bỏ `recipient`, `payment.receivedBy` và `void`.

Lỗi: 404 INVOICE\_NOT\_FOUND (không thuộc căn mình hoặc đã VOID).


Response lỗi mẫu (HTTP 404, `INVOICE_NOT_FOUND` — không tìm thấy hóa đơn):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INVOICE_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 11.6 GET /resident/incidents

Màn hình: **Cư dân – Yêu cầu sự cố (sau khi gửi)** (danh sách và thông báo "Đã gửi yêu cầu" hiện sau khi gửi xong).

Query: `status` (không bắt buộc), `pageNumber`, `pageSize`. Sắp xếp `createdAt` giảm dần.

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy danh sách sự cố cư dân thành công"
  },
  "data": {
    "items": [
      {
        "id": "inc_07",
        "title": "Đèn sảnh tòa A không sáng",
        "status": "NEW",
        "assigneeName": null,
        "cancelReason": null,
        "createdAt": "2026-11-27T09:15:00+07:00"
      }
    ],
    "total": 5,
    "pageNumber": 1,
    "pageSize": 15
  }
}
```

Quy tắc: `assigneeName` null thì hiện "Chưa phân công".


Response lỗi chung: lỗi hệ thống chưa được xử lý riêng trả HTTP 500 theo mẫu tại mục 0; lỗi JWT/role được mô tả tại mục 0.

### 11.7 GET /resident/incidents/{id}

Màn hình: **Cư dân – Chi tiết yêu cầu (Mới, có Hủy)** và **Cư dân – Chi tiết yêu cầu (Đã đóng)** (khối Kết quả xử lý của Ban quản lý, nút Gửi yêu cầu mới).

Response 200:

```json
{
  "meta": {
    "code": 200,
    "message": "Lấy chi tiết sự cố cư dân thành công"
  },
  "data": {
    "id": "inc_08",
    "title": "Đèn cầu thang bộ tầng 8 hỏng",
    "status": "CLOSED",
    "area": "Cầu thang bộ tầng 8",
    "assigneeName": "Lê Minh T",
    "description": "Đèn cầu thang bộ tầng 8 không sáng.",
    "attachments": [
      {
        "id": "att_02",
        "fileName": "cau-thang.jpg",
        "url": "https://res.cloudinary.com/<cloud-name>/image/upload/v1763946600/incidents/2026/11/9a1b2c3d-5e6f-4a7b-8c9d-1e2f3a4b5c6d.jpg"
      }
    ],
    "timeline": [
      {
        "status": "NEW",
        "at": "2026-11-22T08:00:00+07:00",
        "assigneeName": null
      },
      {
        "status": "ACKNOWLEDGED",
        "at": "2026-11-22T09:00:00+07:00",
        "assigneeName": null
      },
      {
        "status": "IN_PROGRESS",
        "at": "2026-11-23T10:00:00+07:00",
        "assigneeName": "Lê Minh T"
      },
      {
        "status": "CLOSED",
        "at": "2026-11-24T15:00:00+07:00",
        "assigneeName": "Lê Minh T"
      }
    ],
    "resultNote": "Đã thay bóng đèn mới.",
    "cancellation": null,
    "canCancel": false,
    "createdAt": "2026-11-22T08:00:00+07:00"
  }
}
```

Quy tắc:

- Cư dân không thấy tên nhân viên BQL thực hiện (`actorName`), chỉ thấy người phụ trách.
- `canCancel` là true khi `status` là NEW (hiện khối Hủy yêu cầu, ghi chú "Chỉ hủy được khi Ban quản lý chưa tiếp nhận").
- `cancellation` có khi CANCELLED. BQL hủy: `reason` có giá trị và `cancelledBy` là MANAGER; cư dân tự hủy: `reason` là null và `cancelledBy` là RESIDENT.
- Lỗi: 404 INCIDENT\_NOT\_FOUND (không thuộc căn mình).


Response lỗi mẫu (HTTP 404, `INCIDENT_NOT_FOUND` — không tìm thấy sự cố):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INCIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 11.8 POST /resident/incidents

Màn hình: **Cư dân – Gửi yêu cầu** (nút Gửi yêu cầu). Ảnh gửi kèm ngay trong request này. Sau khi thành công, frontend chuyển về danh sách (11.6) và hiện thông báo.

Request: `Content-Type: multipart/form-data`. Các phần (part):

| Part | Kiểu | Bắt buộc | Ví dụ |
|---|---|---|---|
| `title` | text | Có | `Đèn sảnh tòa A không sáng` |
| `area` | text | Có | `Sảnh tòa A` |
| `description` | text | Có | `Đèn sảnh tầng trệt tắt từ tối qua.` |
| `files` | file, gửi lặp nhiều lần | Không | `den-sanh.jpg` |

Response 201: dạng chi tiết ở 11.7 với `status` NEW, `canCancel` true, `timeline` có một dòng NEW, `attachments` có `url` của từng ảnh đã lưu.

Quy tắc: `title`, `area`, `description` bắt buộc (mockup đánh dấu \*). Server đặt `channel` = PORTAL, người báo là chủ hộ đang đăng nhập, căn lấy từ JWT. Quy tắc về ảnh và cách lưu giống 10.4. Lỗi: 400 VALIDATION\_ERROR, 422 FILE\_TYPE\_NOT\_ALLOWED, 422 FILE\_TOO\_LARGE, 422 TOO\_MANY\_FILES, 502 STORAGE\_ERROR.


Response lỗi mẫu (HTTP 400, `VALIDATION_ERROR` — request thiếu trường bắt buộc hoặc có giá trị không hợp lệ):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "VALIDATION_ERROR"
  ],
  "code": 400
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

### 11.9 POST /resident/incidents/{id}/cancel

Màn hình: **Cư dân – Chi tiết yêu cầu (Mới, có Hủy)**, nút Hủy yêu cầu. Không có body.

Response 200: dạng chi tiết ở 11.7 với `status` CANCELLED, `canCancel` false, `cancellation` là `{ "reason": null, "cancelledBy": "RESIDENT" }`.

Quy tắc: chỉ khi NEW và thuộc căn của mình. Lỗi: 404 INCIDENT\_NOT\_FOUND, 409 INVALID\_STATUS\_TRANSITION (BQL đã tiếp nhận).


Response lỗi mẫu (HTTP 404, `INCIDENT_NOT_FOUND` — không tìm thấy sự cố):

```json
{
  "message": "System error, please try again later",
  "systemMessage": [
    "INCIDENT_NOT_FOUND"
  ],
  "code": 404
}
```

Các mã lỗi còn lại của API này dùng cùng cấu trúc; xem ý nghĩa tại mục 12.

## 11.10 Realtime sự cố qua WebSocket

Client kết nối STOMP tại `/ws` và gửi access token Keycloak trong STOMP `CONNECT` header:

```text
Authorization: Bearer <access-token>
```

Client chỉ được subscribe đúng một destination theo role:

| Role | Destination | Nội dung |
|---|---|---|
| MANAGER | `/topic/manager/incidents` | Sự cố mới và các thay đổi trạng thái trong toàn hệ thống. |
| RESIDENT | `/user/queue/incidents` | Sự cố mới và các thay đổi trạng thái thuộc căn hộ đang cư trú. |

Server phát bản tin sau khi giao dịch lưu dữ liệu thành công. Payload gồm `eventType` (`CREATED` hoặc `STATUS_CHANGED`), `incidentId`, `apartmentId`, `title`, `area`, `status`, `assigneeName` và `occurredAt`. Client có thể dùng `incidentId` để tải lại chi tiết qua REST khi cần.

Client không được gửi message lên server qua STOMP. Kết nối WebSocket cho phép các origin trong `app.websocket.allowed-origins`; biến môi trường `WEBSOCKET_ALLOWED_ORIGINS` có thể ghi đè danh sách này. Mặc định gồm `http://localhost:4300` và `https://emerald-management-system-fe.onrender.com`. Nhiều origin được phân tách bằng dấu phẩy.

## 12. Mã lỗi

Các API có lỗi nghiệp vụ cụ thể đều trả về `ErrorResponse` theo mẫu tại mục 0. `systemMessage` chứa mã được nêu trong từng API; bảng dưới giải thích ý nghĩa từng mã.

| Mã | HTTP | Ý nghĩa |
|---|---:|---|
| VALIDATION\_ERROR | 400 | Request thiếu trường bắt buộc hoặc có giá trị không hợp lệ. |
| INVALID\_CREDENTIALS | 401 | Tên đăng nhập/mật khẩu không hợp lệ hoặc tài khoản bị khóa. |
| INVALID\_REFRESH\_TOKEN | 401 | Refresh token hết hạn hoặc không hợp lệ. |
| NO\_ACTIVE\_RESIDENCY | 403 | Tài khoản cư dân không có cư trú đang hoạt động. |
| RESIDENT\_ACCOUNT\_NOT\_FOUND | 403 | Không tìm thấy hồ sơ cư dân gắn với tài khoản đăng nhập. |
| RESIDENT\_ACCOUNT\_HAS\_NO\_RESIDENCY | 403 | Tài khoản cư dân không có cư trú đang hoạt động. |
| TOWER\_NOT\_FOUND | 404 | Không tìm thấy tòa nhà được tham chiếu. |
| APARTMENT\_NOT\_FOUND | 404 | Không tìm thấy căn hộ được tham chiếu. |
| RESIDENT\_NOT\_FOUND | 404 | Không tìm thấy hồ sơ cư dân được tham chiếu. |
| RESIDENCY\_NOT\_FOUND | 404 | Không tìm thấy bản ghi cư trú được tham chiếu. |
| VEHICLE\_NOT\_FOUND | 404 | Không tìm thấy phương tiện được tham chiếu. |
| INVOICE\_NOT\_FOUND | 404 | Không tìm thấy hóa đơn hoặc hóa đơn không thuộc phạm vi người gọi được xem. |
| INCIDENT\_NOT\_FOUND | 404 | Không tìm thấy sự cố hoặc sự cố không thuộc phạm vi người gọi được xem. |
| APARTMENT\_CODE\_DUPLICATED | 409 | Mã căn hộ đã được sử dụng. |
| APARTMENT\_ALREADY\_HAS\_HEAD | 409 | Căn hộ đã có chủ hộ đang cư trú. |
| USERNAME\_DUPLICATED | 409 | Tên đăng nhập đã được sử dụng. |
| RESIDENT\_ALREADY\_RESIDING | 409 | Cư dân có CCCD đang cư trú ở căn hộ khác. |
| ACCOUNT\_LOCKED | 409 | Không thể đặt lại mật khẩu vì tài khoản đang bị khóa. |
| ACCOUNT\_ALREADY\_LOCKED | 409 | Tài khoản đã bị khóa. |
| RESIDENCY\_ALREADY\_ENDED | 409 | Cư trú đã kết thúc trước đó. |
| VEHICLE\_ALREADY\_REVOKED | 409 | Thẻ xe đã bị thu hồi. |
| PERIOD\_ALREADY\_EXISTS | 409 | Kỳ hóa đơn cho tháng/năm này đã tồn tại. |
| INVOICE\_NOT\_PENDING | 409 | Hóa đơn không ở trạng thái chờ thanh toán nên không thể thanh toán/hủy. |
| INVALID\_STATUS\_TRANSITION | 409 | Sự cố không thể chuyển sang trạng thái được yêu cầu. |
| PLATE\_NUMBER\_DUPLICATED | 409 | Biển số đã thuộc một phương tiện đang hoạt động. |
| CARD\_NUMBER\_DUPLICATED | 409 | Số thẻ đã thuộc một phương tiện đang hoạt động. |
| APARTMENT\_REPAIRING | 422 | Không thể tạo chủ hộ cho căn hộ đang sửa chữa. |
| NO\_ACCOUNT | 422 | Cư dân không có tài khoản để đặt lại mật khẩu/khóa. |
| INVALID\_END\_DATE | 422 | Ngày chuyển đi trước ngày bắt đầu cư trú. |
| NEW\_HEAD\_REQUIRED | 422 | Căn còn người ở sau khi chủ hộ đi; cần chỉ định chủ hộ mới. |
| NEW\_HEAD\_INVALID | 422 | Người được chọn không phải thành viên đang cư trú hợp lệ của căn hộ. |
| NEW\_HEAD\_ACCOUNT\_REQUIRED | 422 | Thiếu username hoặc mật khẩu ban đầu cho chủ hộ mới. |
| VEHICLE\_ACTION\_REQUIRED | 422 | Chưa chỉ định hành động cho một hoặc nhiều xe đang hoạt động của người chuyển đi. |
| VEHICLE\_ACTION\_INVALID | 422 | Hành động xe hoặc dữ liệu đi kèm không hợp lệ. |
| TRANSFER\_TARGET\_INVALID | 422 | Người nhận xe không phải cư dân hợp lệ trong cùng căn hộ. |
| USER\_NOT\_IN\_APARTMENT | 422 | Người được gán phương tiện không đang cư trú tại căn hộ. |
| VEHICLE\_QUOTA\_EXCEEDED | 422 | Thêm xe sẽ vượt hạn mức của loại xe trong căn hộ. |
| ISSUED\_AT\_IN\_FUTURE | 422 | Ngày cấp thẻ xe nằm trong tương lai. |
| INVALID\_REVOKED\_DATE | 422 | Ngày thu hồi trước ngày cấp hoặc nằm trong tương lai. |
| TARIFF\_NOT\_CONFIGURED | 422 | Thiếu biểu giá cần thiết để tính kỳ hóa đơn. |
| INVALID\_DUE\_DATE | 422 | Hạn thanh toán nhỏ hơn ngày hiện tại. |
| INVALID\_PAID\_DATE | 422 | Ngày thanh toán nằm trong tương lai hoặc trước ngày phát hành hóa đơn. |
| VOID\_NOTE\_REQUIRED | 422 | Phải nhập ghi chú khi lý do hủy hóa đơn là OTHER. |
| RECEIPT\_NOT\_AVAILABLE | 422 | Chưa thể in biên lai vì hóa đơn chưa được thanh toán. |
| INVOICE\_VOID | 422 | Không thể in hóa đơn đã bị hủy. |
| WRONG\_CURRENT\_PASSWORD | 422 | Mật khẩu hiện tại không đúng. |
| WEAK\_PASSWORD | 422 | Mật khẩu không đáp ứng chính sách của Keycloak. |
| SAME\_PASSWORD | 422 | Mật khẩu mới trùng với mật khẩu hiện tại. |
| ASSIGNEE\_REQUIRED | 422 | Cần nhập người phụ trách. |
| CANCEL\_NOTE\_REQUIRED | 422 | Cần nhập ghi chú khi lý do hủy sự cố là OTHER. |
| REPORTER\_REQUIRED | 422 | Cần chọn cư dân báo sự cố hoặc nhập tên người báo. |
| REPORTER\_NOT\_IN\_APARTMENT | 422 | Người báo không đang cư trú tại căn hộ đã chọn. |
| FILE\_TYPE\_NOT\_ALLOWED | 422 | Tệp đính kèm không phải loại ảnh được hỗ trợ. |
| FILE\_TOO\_LARGE | 422 | Tệp ảnh vượt quá dung lượng tối đa. |
| TOO\_MANY\_FILES | 422 | Số lượng ảnh vượt quá giới hạn mỗi yêu cầu. |
| IDENTITY\_PROVIDER\_ERROR | 502 | Không thể hoàn tất thao tác với Keycloak. |
| STORAGE\_ERROR | 502 | Không thể lưu ảnh lên Cloudinary. |
| VEHICLE\_QUOTA\_NOT\_CONFIGURED | 500 | Hệ thống chưa cấu hình hạn mức loại xe. |
| EXPORT\_GENERATION\_FAILED | 500 | Không thể tạo tệp xuất hóa đơn. |
| PDF\_GENERATION\_FAILED | 500 | Không thể tạo tệp PDF hóa đơn/biên lai. |

## 13. Bảng tra: màn hình và endpoint

| Màn hình (mockup) | Endpoint |
|---|---|
| Đăng nhập | `POST /api/v1/auth/login` |
| Làm mới phiên | `POST /api/v1/auth/refresh` |
| Đăng xuất | `POST /api/v1/auth/logout` |
| Đổi mật khẩu lần đầu | `GET /me`, `POST /me/change-password` |
| Tổng quan | `GET /manager/dashboard` |
| Căn hộ – Danh sách | `GET /towers`, `GET /manager/apartments` |
| Căn hộ – Tổng quan | `GET /manager/apartments/{id}` |
| Căn hộ – Cư trú | `GET /manager/apartments/{id}/residencies` |
| Căn hộ – Phương tiện | `GET /manager/apartments/{id}/vehicles` |
| Căn hộ – Hóa đơn | `GET /manager/invoices?apartmentId=` |
| Căn hộ – Sự cố | `GET /manager/incidents?apartmentId=` |
| Căn hộ – Thêm | `GET /towers`, `POST /manager/apartments` |
| Phương tiện – Thêm | `GET /manager/apartments/{id}/vehicles` (hạn mức), `GET /manager/apartments/{id}/residencies?current=true` (người dùng xe), `POST /manager/apartments/{apartmentId}/vehicles` |
| Chuyển đi – Thu hồi thẻ xe | `GET /manager/apartments/{id}/vehicles` (frontend lọc xe của người rời đi), `GET /manager/apartments/{id}/residencies?current=true` (người nhận thẻ), `POST /manager/residencies/{residencyId}/move-out` |
| Chuyển đi – Chủ hộ (chọn chủ hộ mới) | `GET /manager/apartments/{id}/residencies?current=true`, `POST /manager/residencies/{residencyId}/move-out` |
| Cư dân – Danh sách (tên file trong mockup: "Quan hệ và hình thức cư trú") | `GET /towers`, `GET /manager/residents` |
| Cư dân – Hồ sơ | `GET /manager/residents/{id}`, `POST /manager/residents/{id}/account/reset-password`, `POST /manager/residents/{id}/account/lock`; nút Chuyển đi dùng `move-out` |
| Cư dân – Thêm chủ hộ | `GET /manager/apartments?hasHead=false`, `POST /manager/residents/heads` |
| Cư dân – Chỉnh sửa hồ sơ | `GET /manager/residents/{id}`, `PUT /manager/residents/{id}` |
| Hóa đơn – Danh sách | `GET /towers`, `GET /manager/invoices`, `GET /manager/invoices/summary`, `GET /manager/invoices/export`, `POST /manager/invoices/{id}/pay` (dòng Ghi nhận thanh toán) |
| Hóa đơn – Tạo hóa đơn tháng | `GET /manager/billing-periods/available-months`, `GET /manager/fee-tariffs/current`, `GET /manager/billing-periods/preview`, `POST /manager/billing-periods` |
| Hóa đơn – Chi tiết và ghi nhận thanh toán | `GET /manager/invoices/{id}`, `POST /manager/invoices/{id}/pay`, `GET /manager/invoices/{id}/print` |
| Hóa đơn – Hủy | `POST /manager/invoices/{id}/void` |
| Hóa đơn – Chi tiết (đã thanh toán) | `GET /manager/invoices/{id}`, `GET /manager/invoices/{id}/print?type=invoice\|receipt` |
| Sự cố – Danh sách | `GET /towers`, `GET /manager/incidents`, `GET /manager/incidents/summary` |
| Sự cố – BQL tạo thay cư dân | `POST /manager/incidents` (kèm ảnh) |
| Sự cố – Chi tiết (Mới, tiếp nhận) | `GET /manager/incidents/{id}`, `POST .../acknowledge`, `POST .../cancel` |
| Sự cố – Chi tiết (Đã tiếp nhận, phân công) | `GET /manager/incidents/{id}`, `POST .../start`, `POST .../cancel` |
| Sự cố – Chi tiết (Đang xử lý, có Hủy) | `GET /manager/incidents/{id}`, `PATCH .../assignee`, `POST .../complete`, `POST .../revert`, `POST .../cancel` |
| Sự cố – Chi tiết (Đã đóng, chỉ xem) | `GET /manager/incidents/{id}` |
| Sự cố – Chi tiết (Đã hủy, chỉ xem) | `GET /manager/incidents/{id}` |
| Cổng cư dân – Trang chủ | `GET /resident/home` |
| Cư dân – Hóa đơn | `GET /resident/invoices`, `GET /resident/invoices/{id}` (đề xuất) |
| Cư dân – Hồ sơ của tôi | `GET /resident/profile`, `POST /me/change-password` |
| Cư dân – Thêm thành viên | `POST /resident/household-members` |
| Cư dân – Yêu cầu sự cố (sau khi gửi) | `GET /resident/incidents` |
| Cư dân – Gửi yêu cầu | `POST /resident/incidents` (kèm ảnh) |
| Cư dân – Chi tiết yêu cầu (Mới, có Hủy) | `GET /resident/incidents/{id}`, `POST /resident/incidents/{id}/cancel` |
| Cư dân – Chi tiết yêu cầu (Đã đóng) | `GET /resident/incidents/{id}` |

Header chung của mọi màn BQL và cư dân (tên người đăng nhập, "Ban quản lý · Trần Văn Q", "Nguyễn Văn A · A-1205") lấy từ `GET /me`.

## 14. Điểm tôi suy ra hoặc đề xuất thêm, cần bạn duyệt

1. **Tòa của sự cố.** Bảng `incidents` không có cột `towerId`, nên form "BQL tạo thay cư dân" chỉ cần chọn căn hộ, không cần ô Tòa riêng. Giao diện hiển thị căn hộ đã chọn; thông tin tòa, nếu cần, được suy ra từ căn hộ. Request không có `towerId`.
2. **Hình thức thanh toán.** UI hiển thị cố định "Tiền mặt". API không nhận `method` trong request và không lưu hình thức thanh toán; request chỉ có `paidOn` và `note`.
3. **Cư dân tự hủy yêu cầu.** Đã chốt: cư dân hủy không có body; `cancellation.cancelledBy` là RESIDENT và `reason` là null. BQL hủy vẫn bắt buộc có `cancelReason`.
4. **Chi tiết hóa đơn cho cư dân (11.5).** Hai màn cư dân có nút "Xem chi tiết" hóa đơn nhưng danh sách controller không có endpoint này. Tôi đề xuất thêm `GET /resident/invoices/{id}`.
5. **Đổi người phụ trách (10.7).** Chỉ cập nhật người phụ trách hiện tại, không ghi thêm dòng vào Tiến độ để tránh hai dòng "Đang xử lý". Nếu muốn lưu vết thì cần loại event riêng.
6. **Ghi chú kết quả (10.8).** Đã chốt: `note` không bắt buộc; nếu không có ghi chú thì `resultNote` trả về null.
7. **Hai dòng Tiến độ khi BQL tạo hộ (10.4).** Sự cố vào thẳng ACKNOWLEDGED nhưng vẫn ghi hai event (NEW rồi ACKNOWLEDGED) để Tiến độ có dòng "Đã gửi".
8. **Vá mục cũ cho khớp mockup.** Mục 8.2 thêm `apartmentStatus` (mockup hiện nhãn "Đang sửa chữa" ở dòng căn). Mục 6.2 thêm `account.createdAt` (ô "Ngày cấp" tài khoản) và `currentResidency.housemates` (dòng "cùng ở: ...").
9. **Dòng trạng thái cũ trong ghi chú của tôi.** Trước đây tôi ghi nhận sự cố có thêm trạng thái chờ cư dân xác nhận. Mockup và tài liệu controller mới (27/11) đã bỏ trạng thái đó, nên bản thiết kế này theo luồng NEW, ACKNOWLEDGED, IN\_PROGRESS, CLOSED hoặc CANCELLED.
10. **Đã đối chiếu với `emerald_schema.sql`.** `invoices` dùng `void_reason`, `void_note`, `voided_at` và lưu thanh toán trên chính hóa đơn; không có bảng `payments`. `incidents.cancel_reason` và `incident_events.note` đều cho phép null, nên cư dân có thể hủy không kèm lý do và ghi chú kết quả xử lý có thể để trống.
11. **Ảnh sự cố lưu qua backend (thay cho 3.4, 3.5 cũ).** Đã bỏ hai endpoint cấp URL tải lên và URL xem có thời hạn. Ảnh gửi cùng request tạo sự cố (multipart), backend lưu lên Cloudinary và trả `url` để frontend hiển thị trực tiếp. Hệ quả cần biết:
    - Frontend lấy ảnh thẳng từ `url` nên tài nguyên Cloudinary phải cho đọc công khai (hoặc đặt sau một proxy/CDN). Quy tắc cũ "chỉ BQL hoặc cư dân thuộc căn mới xem được ảnh" không còn được kiểm tra ở backend. Tên đối tượng là UUID ngẫu nhiên nên khó đoán, nhưng ai có link thì xem được. Nếu ảnh sự cố cần riêng tư thì phải quay lại URL có thời hạn.
    - Backend cấu hình giới hạn multipart 5 MB mỗi file và 6 MB mỗi request.
    - Backend cần các biến môi trường `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY` và `CLOUDINARY_API_SECRET`; không đặt API secret trong file cấu hình có thể commit.
    - Cột `incident_attachments.storage_key` lưu URL đầy đủ. URL MinIO đã lưu từ trước không được tự chuyển sang Cloudinary; cần chuyển dữ liệu ảnh cũ riêng nếu muốn tiếp tục hiển thị sau khi MinIO ngừng hoạt động.