$ErrorActionPreference='Stop'
# Device-local decoder compatibility. Authentication and transport are untouched.
$Original=Join-Path $PSScriptRoot 'native-local/lib/arm64-v8a/libmirror-jni.so'
$Compatible=Join-Path $PSScriptRoot 'native-local/lib/arm64-v8a/libmirror-jni-huawei.so'
$Expected='CE4209210F31818414B0763D02811A95BCC9B2F77201D90D362FA3A93EE55E75'
if((Get-FileHash -LiteralPath $Original -Algorithm SHA256).Hash -ne $Expected){throw 'Original media runtime differs; review compatibility offsets before building.'}
$MediaBytes=[IO.File]::ReadAllBytes($Original)
# createMediaFormat: omit AMediaFormat_setInt32(low-latency,1) and
# AMediaFormat_setInt32(vendor.low-latency.enable,1). HiSilicon rejects both.
foreach($Patch in @(@(0x9091c,'4D9FFF97'),@(0x90930,'489FFF97'))){
 $Offset=[int]$Patch[0]
 if([BitConverter]::ToString($MediaBytes,$Offset,4).Replace('-','') -ne $Patch[1]){throw 'Decoder patch instruction mismatch'}
 [byte[]]$Nop=0x1f,0x20,0x03,0xd5
 [Array]::Copy($Nop,0,$MediaBytes,$Offset,4)
}
[IO.File]::WriteAllBytes($Compatible,$MediaBytes)
