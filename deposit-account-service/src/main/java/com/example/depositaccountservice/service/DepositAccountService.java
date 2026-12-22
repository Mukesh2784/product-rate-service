package com.example.depositaccountservice.service;

import com.example.depositaccountservice.client.ProductRateClient;
import com.example.depositaccountservice.dto.*;
import com.example.depositaccountservice.entity.*;
import com.example.depositaccountservice.exception.NotFoundException;
import com.example.depositaccountservice.repository.DepositAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;


@Service
public class DepositAccountService {

    private final DepositAccountRepository repository;

    private final ProductRateClient client;

    public DepositAccountService(DepositAccountRepository repository,ProductRateClient client){
        this.repository=repository;this.client=client;
    }

    @Transactional
    public AccountResponse open(OpenAccountRequest request,String bearer) {

        var product=client.product(request.productCode(),bearer);

        if(!Boolean.TRUE.equals(product.active())) throw new IllegalArgumentException("Product is inactive");

        if(!"FD".equals(product.productType()) && !"RD".equals(product.productType()))
            throw new IllegalArgumentException("Unsupported deposit product type");

        if(request.amount().compareTo(product.minDepositAmount())<0 || request.amount().compareTo(product.maxDepositAmount())>0)
            throw new IllegalArgumentException("Amount outside product limits");

        if(request.tenureMonths()<product.minTenureMonths() || request.tenureMonths()>product.maxTenureMonths())
            throw new IllegalArgumentException("Tenure outside product limits");

        if(request.openingDate().isAfter(LocalDate.now()))
            throw new IllegalArgumentException("Opening date cannot be in the future");

        var rate=client.applicable(request.productCode(),request.customerSegment(),request.currency(),
                request.amount(),request.tenureMonths(),request.openingDate(),bearer);

        if(!"APPROVED".equals(rate.approvalStatus()) || rate.annualInterestRate()==null || rate.id()==null)
            throw new IllegalArgumentException("An approved rate is required");

        DepositAccount depositAccount=new DepositAccount();

        depositAccount.accountNumber="DEP-"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
        depositAccount.customerId=request.customerId();depositAccount.productCode=request.productCode();depositAccount.productType=product.productType();
        depositAccount.customerSegment=request.customerSegment();depositAccount.currency=request.currency();depositAccount.amount=request.amount();
        depositAccount.tenureMonths=request.tenureMonths();depositAccount.annualInterestRate=rate.annualInterestRate();depositAccount.rateVersionId=rate.id();
        depositAccount.openingDate=request.openingDate();depositAccount.maturityDate=request.openingDate().plusMonths(request.tenureMonths());
        return AccountResponse.from(repository.save(depositAccount));
    }

    @Transactional(readOnly=true)
    public AccountResponse get(Long id) {
        return AccountResponse.from(repository.findById(id).orElseThrow(()->new NotFoundException("Deposit account not found: "+id)));
    }

    @Transactional(readOnly=true)
    public List<AccountResponse> listByCustomer(String customerId){
        return repository
                .findByCustomerId(customerId)
                .stream()
                .map(AccountResponse::from)
                .toList();
    }

    @Transactional
    public AccountResponse close(Long id) {

        DepositAccount a=repository.findById(id).orElseThrow(()->
                new NotFoundException("Deposit account not found: "+id));

        if(a.status!=AccountStatus.ACTIVE)
            throw new IllegalArgumentException("Only ACTIVE accounts can be closed");

        a.status=AccountStatus.CLOSED;a.closedAt=LocalDate.now();
        return AccountResponse.from(repository.save(a));
    }

}
