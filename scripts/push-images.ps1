# push-images.ps1 - 构建并推送前端和后端 Docker 镜像到阿里云 ACR
# 需要在管理员 PowerShell 中运行 (以管理员身份运行 powershell.exe)

$ErrorActionPreference = "Stop"
$VERSION = "20260630"   # 版本标签，可按需修改
$REGISTRY = "crpi-whf23xq9gnts38m4.cn-shenzhen.personal.cr.aliyuncs.com/app189/app"
$USERNAME = "aliyun4644697220"

# ============================================================
# 1. 修复 Docker 配置文件权限
# ============================================================
Write-Host "[1/5] 修复 Docker config 权限..." -ForegroundColor Cyan
if (Test-Path "$env:USERPROFILE\.docker\config.json") {
    takeown /F "$env:USERPROFILE\.docker\config.json" /A | Out-Null
    icacls "$env:USERPROFILE\.docker\config.json" /grant "Administrators:F" /Q
    Write-Host "  ✓ config.json 权限已修复" -ForegroundColor Green
} else {
    Write-Host "  - config.json 不存在，跳过" -ForegroundColor Yellow
}

# ============================================================
# 2. 登录阿里云 ACR
# ============================================================
Write-Host "[2/5] 登录阿里云 ACR..." -ForegroundColor Cyan
if (-not $env:ACR_PASSWORD) {
    Write-Error "ACR_PASSWORD 环境变量未设置，请先运行：`$env:ACR_PASSWORD = '你的密码'"
    exit 1
}
$env:ACR_PASSWORD | docker login --username=$USERNAME --password-stdin $REGISTRY
Write-Host "  ✓ 登录成功" -ForegroundColor Green

# ============================================================
# 3. 构建并推送后端镜像
# ============================================================
Write-Host "[3/5] 构建后端镜像..." -ForegroundColor Cyan
$BACKEND_TAG = "$REGISTRY`:backend-$VERSION"
docker build --no-cache -t $BACKEND_TAG -f dockerfile .
Write-Host "  ✓ 后端镜像构建完成: $BACKEND_TAG" -ForegroundColor Green

Write-Host "     推送后端镜像..." -ForegroundColor Cyan
docker push $BACKEND_TAG
Write-Host "  ✓ 后端镜像推送完成" -ForegroundColor Green

# ============================================================
# 4. 构建并推送前端镜像
# ============================================================
Write-Host "[4/5] 构建前端镜像..." -ForegroundColor Cyan
$FRONTEND_TAG = "$REGISTRY`:frontend-$VERSION"
docker build --no-cache -t $FRONTEND_TAG -f frontend/dockerfile frontend/
Write-Host "  ✓ 前端镜像构建完成: $FRONTEND_TAG" -ForegroundColor Green

Write-Host "     推送前端镜像..." -ForegroundColor Cyan
docker push $FRONTEND_TAG
Write-Host "  ✓ 前端镜像推送完成" -ForegroundColor Green

# ============================================================
# 5. 验证
# ============================================================
Write-Host "[5/5] 验证镜像..." -ForegroundColor Cyan
docker images --filter "reference=$REGISTRY/*" --format "table {{.Repository}}:{{.Tag}}`t{{.Size}}"
Write-Host ""
Write-Host "========================================" -ForegroundColor Green
Write-Host "  全部完成！" -ForegroundColor Green
Write-Host "  后端: $REGISTRY:backend-$VERSION"
Write-Host "  前端: $REGISTRY:frontend-$VERSION"
Write-Host "========================================" -ForegroundColor Green
