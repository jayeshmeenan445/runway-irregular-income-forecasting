package com.runway.ingestion.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ImportMappingForm {
    @NotBlank private String accountId;
    @NotBlank private String dateColumn;
    @NotBlank private String dateFormat;
    @NotBlank private String descriptionColumn;
    private String amountColumn;
    private String debitColumn;
    private String creditColumn;
    private String balanceColumn;
    @Size(max = 100) private String mappingName;
    private boolean saveMapping;

    public String getAccountId() { return accountId; }
    public void setAccountId(String value) { accountId = value; }
    public String getDateColumn() { return dateColumn; }
    public void setDateColumn(String value) { dateColumn = value; }
    public String getDateFormat() { return dateFormat; }
    public void setDateFormat(String value) { dateFormat = value; }
    public String getDescriptionColumn() { return descriptionColumn; }
    public void setDescriptionColumn(String value) { descriptionColumn = value; }
    public String getAmountColumn() { return amountColumn; }
    public void setAmountColumn(String value) { amountColumn = value; }
    public String getDebitColumn() { return debitColumn; }
    public void setDebitColumn(String value) { debitColumn = value; }
    public String getCreditColumn() { return creditColumn; }
    public void setCreditColumn(String value) { creditColumn = value; }
    public String getBalanceColumn() { return balanceColumn; }
    public void setBalanceColumn(String value) { balanceColumn = value; }
    public String getMappingName() { return mappingName; }
    public void setMappingName(String value) { mappingName = value; }
    public boolean isSaveMapping() { return saveMapping; }
    public void setSaveMapping(boolean value) { saveMapping = value; }
}
