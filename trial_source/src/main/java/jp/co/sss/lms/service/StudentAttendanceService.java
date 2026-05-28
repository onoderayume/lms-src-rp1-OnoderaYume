package jp.co.sss.lms.service;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.validation.BindingResult;

import jp.co.sss.lms.dto.AttendanceManagementDto;
import jp.co.sss.lms.dto.LoginUserDto;
import jp.co.sss.lms.entity.TStudentAttendance;
import jp.co.sss.lms.enums.AttendanceStatusEnum;
import jp.co.sss.lms.form.AttendanceForm;
import jp.co.sss.lms.form.DailyAttendanceForm;
import jp.co.sss.lms.mapper.TStudentAttendanceMapper;
import jp.co.sss.lms.util.AttendanceUtil;
import jp.co.sss.lms.util.Constants;
import jp.co.sss.lms.util.DateUtil;
import jp.co.sss.lms.util.LoginUserUtil;
import jp.co.sss.lms.util.MessageUtil;
import jp.co.sss.lms.util.TrainingTime;

/**
 * 勤怠情報（受講生入力）サービス
 * 
 * @author 東京ITスクール
 */
@Service
public class StudentAttendanceService {

	@Autowired
	private DateUtil dateUtil;
	@Autowired
	private AttendanceUtil attendanceUtil;
	@Autowired
	private MessageUtil messageUtil;
	@Autowired
	private LoginUserUtil loginUserUtil;
	@Autowired
	private LoginUserDto loginUserDto;
	@Autowired
	private TStudentAttendanceMapper tStudentAttendanceMapper;
	
	/**
	 * 勤怠情報（受講生入力）未入力チェック
	 * 
	 * @author 小野寺結芽 – Task.25
	 * @return 未入力件数が1件以上あればtrue、0件ならfalse
	 * @throws ParseException
	 */
	public Boolean notEnterCheck() throws ParseException {
		// a. SimpleDateFormatクラスでフォーマットパターンを設定する
		SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");

		// b. 現在日付を取得
		Date today = new Date();

		// 時分秒を切り捨てるため、一度文字列にしてからDate型に戻す
		String todayStr = sdf.format(today);
		Date todayOnly = sdf.parse(todayStr);

		// 未入力件数を取得
		// 第3引数を時分秒をクリアした「todayOnly」に変更
		int notEnterCount = tStudentAttendanceMapper.notEnterCount(
				loginUserDto.getLmsUserId(), // ログインユーザーのID
				Constants.DB_FLG_FALSE, 
				todayOnly // training_date (今日より前を判定するための基準日)
		);

		// 件数が0より大きければtrue、そうでなければfalseを返す
		return notEnterCount > 0;
	}
	
	/**
	 * 勤怠更新時の入力チェック
	 * 
	 * @author 小野寺結芽 _ Task.27
	 * @param attendanceForm フォーム
	 * @param result バリデーション結果
	 */
	public void updateInputCheck(AttendanceForm attendanceForm, BindingResult result) {
		
		// 日次の勤怠フォームリスト取得
	    List<DailyAttendanceForm> list = attendanceForm.getAttendanceList();
	    if (list == null) return;

	    //リストの件数分、チェックを行う
        for (int i = 0; i < list.size(); i++) {
            // 「i番目（特定の日）のデータ」を1日分だけ取り出してdailyFormに代入
            DailyAttendanceForm dailyForm = list.get(i);
            
            // パス全体（1行目の備考欄）の、プレフィックス（1行目の）の部分 
            // 例: attendanceList[0].note(どの行のエラーかを識別させるため)
            String pathPrefix = "attendanceList[" + i + "].";
            
            // あとで使う値をローカル変数(一時的に使う)に整理
            String note = dailyForm.getNote(); // 備考
            Integer startHour = dailyForm.getTrainingStartTimeHour(); // 出勤hour
            Integer startMin = dailyForm.getTrainingStartTimeMinute(); // 出勤minute
            Integer endHour = dailyForm.getTrainingEndTimeHour(); // 退勤hour
            Integer endMin = dailyForm.getTrainingEndTimeMinute(); // 退勤minute
            Integer blankTime = dailyForm.getBlankTime(); //中抜けor休憩

            // 1. 備考の文字数チェック
            // maxlength「{0}の長さが最大値({1})を超えています。」
            if (note != null && note.length() > 100) {
                // 引数: 何行目の備考、メッセージID、メッセージの引数{0}{1}、デフォルトメッセージ
                result.rejectValue(pathPrefix + "note", "maxlength", new Object[]{"備考", 100}, null);
                // Object[]：型の違うデータ（文字列と数字）を配列にして扱う
            }

            // 2. 時・分の片側未入力チェック
            // input.invalid「{0}が正しく入力されていません。」 
            boolean hasStartError = false; // 出勤エラー
            boolean hasEndError = false; // 退勤エラー

            // 出勤時間(hh:mm)の片側未入力チェック
            if ((startHour != null && startMin == null) || (startHour == null && startMin != null)) {
                result.rejectValue(pathPrefix + "trainingStartTimeHour", "input.invalid", new Object[]{"出勤時間"}, null);
                hasStartError = true; // この日に出勤の入力エラーがあったことを記憶しておくためのフラグ
            }

            // 退勤時間(hh:mm)の片側未入力チェック
            if ((endHour != null && endMin == null) || (endHour == null && endMin != null)) {
                result.rejectValue(pathPrefix + "trainingEndTimeHour", "input.invalid", new Object[]{"退勤時間"}, null);
                hasEndError = true; // この日に退勤の入力エラーがあったことを記憶しておくためのフラグ
            }

            // 3. 「出勤なし、退勤あり」の矛盾チェック
            // attendance.punchInEmpty「出勤情報がないため退勤情報を入力出来ません」
            boolean isStartEmpty = (startHour == null && startMin == null); // 出勤時分ないのに
            boolean isEndExist = (endHour != null && endMin != null); // 退勤時分はある

            if (isStartEmpty && isEndExist) {
                result.rejectValue(pathPrefix + "trainingEndTimeHour", "attendance.punchInEmpty", null, null); // パンチイン:出勤打刻
                continue; // この行で致命的な矛盾があるため、以降はスキップして次の日のループへ
            }

            // 4. 出勤＞退勤の矛盾チェック（エラーがまだない場合のみ実施）
            // attendance.trainingTimeRange「退勤時刻[{0}]は出勤時刻[{1}]より後でなければいけません。」
            boolean isStartExist = (startHour != null && startMin != null); // 出勤時分、入力済み
            
            if (!hasStartError && !hasEndError && isStartExist && isEndExist) { // 片側入力エラーがなく、かつ出勤・退勤のどちらも入力されている場合
                // 分単位に換算して大小を比較
                int startTotalMinutes = (startHour * 60) + startMin; // 例：09:00 → 540分
                int endTotalMinutes = (endHour * 60) + endMin; // 例：18:00 → 1080分

                if (startTotalMinutes >= endTotalMinutes) { // 矛盾
                    // 表示用文字列の作成
                    String startTimeStr = String.format("%02d:%02d", startHour, startMin); // (例: "09:00")出勤時刻[{1}]
                    String endTimeStr = String.format("%02d:%02d", endHour, endMin); // (例: "18:00")退勤時刻[{0}]
                    
                    result.rejectValue(pathPrefix + "trainingEndTimeHour", "attendance.trainingTimeRange", new Object[]{endTimeStr, startTimeStr}, null);
                    continue; // 時刻が不正なので、次のチェックはスキップして次の日のループへ
                }

                // 5. 中抜け時間の妥当性チェック
                // attendance.blankTimeError「中抜け時間が勤務時間を超えています。」
                if (blankTime != null) {
                    // 勤務時間（出退勤の差分）を計算
                    int workMinutes = endTotalMinutes - startTotalMinutes;
                    
                    if (blankTime > workMinutes) { // 矛盾
                        result.rejectValue(pathPrefix + "blankTime", "attendance.blankTimeError", null, null);
                    }
                }
            }
        }
	}

	/**
	 * 勤怠一覧情報取得
	 * 
	 * @param courseId
	 * @param lmsUserId
	 * @return 勤怠管理画面用DTOリスト
	 */
	public List<AttendanceManagementDto> getAttendanceManagement(Integer courseId,
			Integer lmsUserId) {

		// 勤怠管理リストの取得
		List<AttendanceManagementDto> attendanceManagementDtoList = tStudentAttendanceMapper
				.getAttendanceManagement(courseId, lmsUserId, Constants.DB_FLG_FALSE);
		for (AttendanceManagementDto dto : attendanceManagementDtoList) {
			// 中抜け時間を設定
			if (dto.getBlankTime() != null) {
				TrainingTime blankTime = attendanceUtil.calcBlankTime(dto.getBlankTime());
				dto.setBlankTimeValue(String.valueOf(blankTime));
			}
			// 遅刻早退区分判定
			AttendanceStatusEnum statusEnum = AttendanceStatusEnum.getEnum(dto.getStatus());
			if (statusEnum != null) {
				dto.setStatusDispName(statusEnum.name);
			}
		}

		return attendanceManagementDtoList;
	}

	/**
	 * 出退勤更新前のチェック
	 * 
	 * @param attendanceType
	 * @return エラーメッセージ
	 */
	public String punchCheck(Short attendanceType) {
		Date trainingDate = attendanceUtil.getTrainingDate();
		// 権限チェック
		if (!loginUserUtil.isStudent()) {
			return messageUtil.getMessage(Constants.VALID_KEY_AUTHORIZATION);
		}
		// 研修日チェック
		if (!attendanceUtil.isWorkDay(loginUserDto.getCourseId(), trainingDate)) {
			return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_NOTWORKDAY);
		}
		// 登録情報チェック
		TStudentAttendance tStudentAttendance = tStudentAttendanceMapper
				.findByLmsUserIdAndTrainingDate(loginUserDto.getLmsUserId(), trainingDate,
						Constants.DB_FLG_FALSE);
		switch (attendanceType) {
		case Constants.CODE_VAL_ATWORK:
			if (tStudentAttendance != null
					&& !tStudentAttendance.getTrainingStartTime().equals("")) {
				// 本日の勤怠情報は既に入力されています。直接編集してください。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_PUNCHALREADYEXISTS);
			}
			break;
		case Constants.CODE_VAL_LEAVING:
			if (tStudentAttendance == null
					|| tStudentAttendance.getTrainingStartTime().equals("")) {
				// 出勤情報がないため退勤情報を入力出来ません。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_PUNCHINEMPTY);
			}
			if (!tStudentAttendance.getTrainingEndTime().equals("")) {
				// 本日の勤怠情報は既に入力されています。直接編集してください。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_PUNCHALREADYEXISTS);
			}
			TrainingTime trainingStartTime = new TrainingTime(
					tStudentAttendance.getTrainingStartTime());
			TrainingTime trainingEndTime = new TrainingTime();
			if (trainingStartTime.compareTo(trainingEndTime) > 0) {
				// 退勤時刻は出勤時刻より後でなければいけません。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_TRAININGTIMERANGE);
			}
			break;
		}
		return null;
	}

	/**
	 * 出勤ボタン処理
	 * 
	 * @return 完了メッセージ
	 */
	public String setPunchIn() {
		// 当日日付
		Date date = new Date();
		// 本日の研修日
		Date trainingDate = attendanceUtil.getTrainingDate();
		// 現在の研修時刻
		TrainingTime trainingStartTime = new TrainingTime();
		// 遅刻早退ステータス
		AttendanceStatusEnum attendanceStatusEnum = attendanceUtil.getStatus(trainingStartTime,
				null);
		// 研修日の勤怠情報取得
		TStudentAttendance tStudentAttendance = tStudentAttendanceMapper
				.findByLmsUserIdAndTrainingDate(loginUserDto.getLmsUserId(), trainingDate,
						Constants.DB_FLG_FALSE);
		if (tStudentAttendance == null) {
			// 登録処理
			tStudentAttendance = new TStudentAttendance();
			tStudentAttendance.setLmsUserId(loginUserDto.getLmsUserId());
			tStudentAttendance.setTrainingDate(trainingDate);
			tStudentAttendance.setTrainingStartTime(trainingStartTime.toString());
			tStudentAttendance.setTrainingEndTime("");
			tStudentAttendance.setStatus(attendanceStatusEnum.code);
			tStudentAttendance.setNote("");
			tStudentAttendance.setAccountId(loginUserDto.getAccountId());
			tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
			tStudentAttendance.setFirstCreateUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setFirstCreateDate(date);
			tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setLastModifiedDate(date);
			tStudentAttendance.setBlankTime(null);
			tStudentAttendanceMapper.insert(tStudentAttendance);
		} else {
			// 更新処理
			tStudentAttendance.setTrainingStartTime(trainingStartTime.toString());
			tStudentAttendance.setStatus(attendanceStatusEnum.code);
			tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
			tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setLastModifiedDate(date);
			tStudentAttendanceMapper.update(tStudentAttendance);
		}
		// 完了メッセージ
		return messageUtil.getMessage(Constants.PROP_KEY_ATTENDANCE_UPDATE_NOTICE);
	}

	/**
	 * 退勤ボタン処理
	 * 
	 * @return 完了メッセージ
	 */
	public String setPunchOut() {
		// 当日日付
		Date date = new Date();
		// 本日の研修日
		Date trainingDate = attendanceUtil.getTrainingDate();
		// 研修日の勤怠情報取得
		TStudentAttendance tStudentAttendance = tStudentAttendanceMapper
				.findByLmsUserIdAndTrainingDate(loginUserDto.getLmsUserId(), trainingDate,
						Constants.DB_FLG_FALSE);
		// 出退勤時刻
		TrainingTime trainingStartTime = new TrainingTime(
				tStudentAttendance.getTrainingStartTime());
		TrainingTime trainingEndTime = new TrainingTime();
		// 遅刻早退ステータス
		AttendanceStatusEnum attendanceStatusEnum = attendanceUtil.getStatus(trainingStartTime,
				trainingEndTime);
		// 更新処理
		tStudentAttendance.setTrainingEndTime(trainingEndTime.toString());
		tStudentAttendance.setStatus(attendanceStatusEnum.code);
		tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
		tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
		tStudentAttendance.setLastModifiedDate(date);
		tStudentAttendanceMapper.update(tStudentAttendance);
		// 完了メッセージ
		return messageUtil.getMessage(Constants.PROP_KEY_ATTENDANCE_UPDATE_NOTICE);
	}

	/**
	 * 勤怠フォームへ設定
	 * 
	 * @param attendanceManagementDtoList
	 * @return 勤怠編集フォーム
	 */
	public AttendanceForm setAttendanceForm(
			List<AttendanceManagementDto> attendanceManagementDtoList) {

		AttendanceForm attendanceForm = new AttendanceForm();
		attendanceForm.setAttendanceList(new ArrayList<DailyAttendanceForm>());
		attendanceForm.setLmsUserId(loginUserDto.getLmsUserId());
		attendanceForm.setUserName(loginUserDto.getUserName());
		attendanceForm.setLeaveFlg(loginUserDto.getLeaveFlg());
		// ここからTask26 @author 小野寺結芽
		attendanceForm.setBlankTimes(attendanceUtil.setBlankTime());
		attendanceForm.setHourMap(attendanceUtil.getHourMap());
		attendanceForm.setMinuteMap(attendanceUtil.getMinuteMap());
		//ここまでTask26

		// 途中退校している場合のみ設定
		if (loginUserDto.getLeaveDate() != null) {
			attendanceForm
					.setLeaveDate(dateUtil.dateToString(loginUserDto.getLeaveDate(), "yyyy-MM-dd"));
			attendanceForm.setDispLeaveDate(
					dateUtil.dateToString(loginUserDto.getLeaveDate(), "yyyy年M月d日"));
		}

		// 勤怠管理リストの件数分、日次の勤怠フォームに移し替え
		for (AttendanceManagementDto attendanceManagementDto : attendanceManagementDtoList) {
			DailyAttendanceForm dailyAttendanceForm = new DailyAttendanceForm();
			dailyAttendanceForm
					.setStudentAttendanceId(attendanceManagementDto.getStudentAttendanceId());
			dailyAttendanceForm
					.setTrainingDate(dateUtil.toString(attendanceManagementDto.getTrainingDate()));
			dailyAttendanceForm
					.setTrainingStartTime(attendanceManagementDto.getTrainingStartTime());
			dailyAttendanceForm.setTrainingEndTime(attendanceManagementDto.getTrainingEndTime());
			if (attendanceManagementDto.getBlankTime() != null) {
				dailyAttendanceForm.setBlankTime(attendanceManagementDto.getBlankTime());
				dailyAttendanceForm.setBlankTimeValue(String.valueOf(
						attendanceUtil.calcBlankTime(attendanceManagementDto.getBlankTime())));
			}
			// ここからTask26 @author 小野寺結芽
			// DTOから取得した文字列("hh:mm")を、時と分に分解してFormの各変数にセット
			String startTime = attendanceManagementDto.getTrainingStartTime();
			dailyAttendanceForm.setTrainingStartTimeHour(attendanceUtil.getHour(startTime));
			dailyAttendanceForm.setTrainingStartTimeMinute(attendanceUtil.getMinute(startTime));

			String endTime = attendanceManagementDto.getTrainingEndTime();
			dailyAttendanceForm.setTrainingEndTimeHour(attendanceUtil.getHour(endTime));
			dailyAttendanceForm.setTrainingEndTimeMinute(attendanceUtil.getMinute(endTime));
			// ここまでTask26
			dailyAttendanceForm.setStatus(String.valueOf(attendanceManagementDto.getStatus()));
			dailyAttendanceForm.setNote(attendanceManagementDto.getNote());
			dailyAttendanceForm.setSectionName(attendanceManagementDto.getSectionName());
			dailyAttendanceForm.setIsToday(attendanceManagementDto.getIsToday());
			dailyAttendanceForm.setDispTrainingDate(dateUtil
					.dateToString(attendanceManagementDto.getTrainingDate(), "yyyy年M月d日(E)"));
			dailyAttendanceForm.setStatusDispName(attendanceManagementDto.getStatusDispName());

			attendanceForm.getAttendanceList().add(dailyAttendanceForm);
		}

		return attendanceForm;
	}

	/**
	 * 勤怠登録・更新処理
	 * 
	 * @param attendanceForm
	 * @return 完了メッセージ
	 * @throws ParseException
	 */
	public String update(AttendanceForm attendanceForm) throws ParseException {

		Integer lmsUserId = loginUserUtil.isStudent() ? loginUserDto.getLmsUserId()
				: attendanceForm.getLmsUserId();

		// 現在の勤怠情報（受講生入力）リストを取得
		List<TStudentAttendance> tStudentAttendanceList = tStudentAttendanceMapper
				.findByLmsUserId(lmsUserId, Constants.DB_FLG_FALSE);

		// 入力された情報を更新用のエンティティに移し替え
		Date date = new Date();
		for (DailyAttendanceForm dailyAttendanceForm : attendanceForm.getAttendanceList()) {

			// 更新用エンティティ作成
			TStudentAttendance tStudentAttendance = new TStudentAttendance();
			// 日次勤怠フォームから更新用のエンティティにコピー
			BeanUtils.copyProperties(dailyAttendanceForm, tStudentAttendance);
			// 研修日付
			tStudentAttendance
					.setTrainingDate(dateUtil.parse(dailyAttendanceForm.getTrainingDate()));
			// 現在の勤怠情報リストのうち、研修日が同じものを更新用エンティティで上書き
			for (TStudentAttendance entity : tStudentAttendanceList) {
				if (entity.getTrainingDate().equals(tStudentAttendance.getTrainingDate())) {
					tStudentAttendance = entity;
					break;
				}
			}
			tStudentAttendance.setLmsUserId(lmsUserId);
			tStudentAttendance.setAccountId(loginUserDto.getAccountId());
			// 出勤時刻整形
			TrainingTime trainingStartTime = null;
			trainingStartTime = new TrainingTime(dailyAttendanceForm.getTrainingStartTime());
			tStudentAttendance.setTrainingStartTime(trainingStartTime.getFormattedString());
			// 退勤時刻整形
			TrainingTime trainingEndTime = null;
			trainingEndTime = new TrainingTime(dailyAttendanceForm.getTrainingEndTime());
			tStudentAttendance.setTrainingEndTime(trainingEndTime.getFormattedString());
			// 中抜け時間
			tStudentAttendance.setBlankTime(dailyAttendanceForm.getBlankTime());
			// 遅刻早退ステータス
			if ((trainingStartTime != null || trainingEndTime != null)
					&& !dailyAttendanceForm.getStatusDispName().equals("欠席")) {
				AttendanceStatusEnum attendanceStatusEnum = attendanceUtil
						.getStatus(trainingStartTime, trainingEndTime);
				tStudentAttendance.setStatus(attendanceStatusEnum.code);
			}
			// 備考
			tStudentAttendance.setNote(dailyAttendanceForm.getNote());
			// 更新者と更新日時
			tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setLastModifiedDate(date);
			// 削除フラグ
			tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
			// 登録用Listへ追加
			tStudentAttendanceList.add(tStudentAttendance);
		}
		// 登録・更新処理
		for (TStudentAttendance tStudentAttendance : tStudentAttendanceList) {
			if (tStudentAttendance.getStudentAttendanceId() == null) {
				tStudentAttendance.setFirstCreateUser(loginUserDto.getLmsUserId());
				tStudentAttendance.setFirstCreateDate(date);
				tStudentAttendanceMapper.insert(tStudentAttendance);
			} else {
				tStudentAttendanceMapper.update(tStudentAttendance);
			}
		}
		// 完了メッセージ
		return messageUtil.getMessage(Constants.PROP_KEY_ATTENDANCE_UPDATE_NOTICE);
	}
	
	/**
	 * フォーム内の「時」と「分」の入力を、「hh:mm」形式の文字列に変換してセット
	 * 
	 * @param AttendanceForm attendanceForm 
	 */
	public void formatConversion(AttendanceForm attendanceForm) {
		// フォーム内のリストをループ処理
		for (DailyAttendanceForm dailyAttendanceForm : attendanceForm.getAttendanceList()) {
			
			// 出勤の「時」「分」が共に入力されている場合、%02d:%02d 形式でセット
			if (dailyAttendanceForm.getTrainingStartTimeHour() != null && dailyAttendanceForm.getTrainingStartTimeMinute() != null) {
				String formattedStartTime = String.format("%02d:%02d", 
						dailyAttendanceForm.getTrainingStartTimeHour(), 
						dailyAttendanceForm.getTrainingStartTimeMinute());
				dailyAttendanceForm.setTrainingStartTime(formattedStartTime);
			} else {
				dailyAttendanceForm.setTrainingStartTime(null);
			}
			
			// 退勤の「時」「分」が共に入力されている場合、%02d:%02d 形式でセット
			if (dailyAttendanceForm.getTrainingEndTimeHour() != null && dailyAttendanceForm.getTrainingEndTimeMinute() != null) {
				String formattedEndTime = String.format("%02d:%02d", 
						dailyAttendanceForm.getTrainingEndTimeHour(), 
						dailyAttendanceForm.getTrainingEndTimeMinute());
				dailyAttendanceForm.setTrainingEndTime(formattedEndTime);
			} else {
				dailyAttendanceForm.setTrainingEndTime(null);
			}
		}
	}

}
