; Installer für Windows, nur für den angemeldeten Benutzer (ohne Administrator). Gebaut von scripts/build-windows.sh
Unicode true
SetCompressor /SOLID /FINAL lzma
SetCompressorDictSize 64
!include MUI2.nsh
!include x64.nsh
!include WinVer.nsh

!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\PocketMusic"
Name "PocketMusic"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\PocketMusic"
RequestExecutionLevel user
BrandingText "PocketMusic ${VER}"
VIProductVersion "${VER}.0"
VIAddVersionKey /LANG=1031 ProductName "PocketMusic"
VIAddVersionKey /LANG=1031 ProductVersion "${VER}"
VIAddVersionKey /LANG=1031 FileVersion "${VER}"
VIAddVersionKey /LANG=1031 FileDescription "PocketMusic installieren"
VIAddVersionKey /LANG=1031 LegalCopyright "PocketMusic"

!define MUI_ICON "${SRC}/PocketMusic.ico"
!define MUI_UNICON "${SRC}/PocketMusic.ico"
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_FUNCTION Start
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"

; Läuft die App, sind ihre Dateien gesperrt. Name wie in windows.py
!macro WAIT_CLOSED
  ${Do}
    System::Call 'kernel32::OpenMutexW(i 0x100000, i 0, w "Local\de.pocketmusic.PocketMusic") p .r0'
    ${If} $0 P= 0
      ${Break}
    ${EndIf}
    System::Call 'kernel32::CloseHandle(p r0)'
    MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "Bitte zuerst PocketMusic schließen." /SD IDCANCEL IDRETRY +2
    Abort
  ${Loop}
!macroend

!macro CLEAR
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\python"
  RMDir /r "$INSTDIR\mpv"
!macroend

Function .onInit
  ${IfNot} ${RunningX64}
  ${OrIfNot} ${AtLeastWin10}
    MessageBox MB_OK|MB_ICONSTOP "PocketMusic braucht Windows 10 oder 11 mit 64 Bit." /SD IDOK
    Abort
  ${EndIf}
  !insertmacro WAIT_CLOSED
FunctionEnd

Function un.onInit
  !insertmacro WAIT_CLOSED
FunctionEnd

Function Start
  ExecShell "" "$SMPROGRAMS\PocketMusic.lnk"
FunctionEnd

Section
  !insertmacro CLEAR
  SetOutPath "$INSTDIR"
  File /r "${SRC}/*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  ; Arbeitsordner der Verknüpfungen
  SetOutPath "$INSTDIR\app"
  CreateShortcut "$SMPROGRAMS\PocketMusic.lnk" "$INSTDIR\python\pythonw.exe" "-m pocketmusic.windows" "$INSTDIR\PocketMusic.ico" 0
  CreateShortcut "$DESKTOP\PocketMusic.lnk" "$INSTDIR\python\pythonw.exe" "-m pocketmusic.windows" "$INSTDIR\PocketMusic.ico" 0
  WriteRegStr HKCU "${KEY}" "DisplayName" "PocketMusic"
  WriteRegStr HKCU "${KEY}" "DisplayVersion" "${VER}"
  WriteRegStr HKCU "${KEY}" "Publisher" "PocketMusic"
  WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\PocketMusic.ico"
  WriteRegStr HKCU "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKCU "${KEY}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegStr HKCU "${KEY}" "URLInfoAbout" "https://github.com/Krypt0pr0xy/PocketMusic"
  WriteRegDWORD HKCU "${KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
  SectionGetSize 0 $0
  WriteRegDWORD HKCU "${KEY}" "EstimatedSize" $0
SectionEnd

; Musik, Videos und Einstellungen (%APPDATA%\PocketMusic) bleiben
Section "Uninstall"
  SetOutPath "$TEMP"
  !insertmacro CLEAR
  Delete "$INSTDIR\PocketMusic.ico"
  Delete "$INSTDIR\LIZENZEN.txt"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  RMDir /r "$LOCALAPPDATA\PocketMusic"
  Delete "$SMPROGRAMS\PocketMusic.lnk"
  Delete "$DESKTOP\PocketMusic.lnk"
  DeleteRegKey HKCU "${KEY}"
SectionEnd
